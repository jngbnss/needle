import asyncio
import json
import os
import unittest
from unittest.mock import AsyncMock, patch

import httpx
import psycopg
from fastapi.testclient import TestClient

from app.dev_chat import ChatError, PATH, SearchClient, model_call
from app.main import create_app
from app.model_runtime import ModelPreparationError, ModelPreparationTimeout


RESULT = {"answer": "식대는 12,345원입니다.", "sources": [{
    "document_id": 900001, "document_version": 1, "chunk_order": 0,
    "chunk_text": "식대는 12,345원입니다.", "source_location": "meal.txt:chars[0:20]",
    "distance": 0.01, "model_name": "internal-model",
}]}


def demo_app():
    with patch.dict(os.environ, {"ENABLE_DEV_CHAT": "true", "DEV_CHAT_DATABASE_URL": "dbname=needle_demo_unit"}):
        app = create_app(warm_models=False)
    app.state.dev_chat.answer = AsyncMock(return_value=RESULT)
    return app


class DevChatTests(unittest.TestCase):
    def setUp(self):
        self.app = demo_app()
        self.service = self.app.state.dev_chat
        self.client = TestClient(self.app)
        self.addCleanup(self.client.close)

    def assert_error(self, response, status, code):
        self.assertEqual(response.status_code, status, response.text)
        data = response.json()
        self.assertEqual(data["error"]["code"], code)
        self.assertEqual(response.headers["X-Request-ID"], data["requestId"])
        self.assertNotIn("answer", data)

    def test_preparation_has_separate_budget(self):
        class Runtime:
            prepare_timeout = 1

            async def ensure_ready(self):
                await asyncio.sleep(0.08)

        self.service.runtime = Runtime()
        self.service.deadline = 0.05
        response = self.client.post(PATH, json={"question": "meal"})
        self.assertEqual(response.status_code, 200, response.text)
        self.assertFalse(self.service.active)

    def test_preparation_errors_release_slot_and_skip_answer(self):
        class Runtime:
            prepare_timeout = 1

        for error, status, code in ((ModelPreparationError(), 503, "NOT_READY"),
                                    (ModelPreparationTimeout(), 504, "TIMEOUT")):
            with self.subTest(error=type(error).__name__):
                runtime = Runtime()
                runtime.ensure_ready = AsyncMock(side_effect=error)
                self.service.runtime = runtime
                self.assert_error(self.client.post(PATH, json={"question": "meal"}), status, code)
                self.service.answer.assert_not_awaited()
                self.assertFalse(self.service.active)

    def test_disabled_model_readiness_is_not_healthy(self):
        response = self.client.get('/health/models')
        self.assertEqual(response.status_code, 503)
        self.assertEqual(response.json(), {'status': 'disabled'})

    def test_success_maps_sources_trims_question_and_hides_internal_fields(self):
        response = self.client.post(PATH, json={"question": " \u0085식대?\u3000"})
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json()["requestId"], response.headers["X-Request-ID"])
        self.assertEqual(self.service.answer.await_args.args[0], "식대?")
        self.assertEqual(response.json()["sources"][0], {
            "documentId": 900001, "documentVersion": 1, "chunkOrder": 0,
            "chunkText": "식대는 12,345원입니다.", "sourceLocation": "meal.txt:chars[0:20]",
        })
        self.assertNotIn("distance", response.text)
        self.assertNotIn("internal-model", response.text)

    def test_invalid_question_types_and_whitespace_do_not_start_work(self):
        for payload in ({}, [], None, {"question": None}, {"question": 1},
                        {"question": True}, {"question": []}, {"question": {}},
                        {"question": ""}, {"question": " \t\n\u0085"}):
            with self.subTest(payload=payload):
                self.assert_error(self.client.post(PATH, content=json.dumps(payload), headers={"Content-Type": "application/json"}), 400, "INVALID_REQUEST")
        self.service.answer.assert_not_awaited()

    def test_unicode_length_boundaries_and_invalid_characters(self):
        for question in ("가" * 2000, "😀" * 2000, "한글\n질문"):
            self.assertEqual(self.client.post(PATH, json={"question": question}).status_code, 200)
        for question in ("가" * 2001, "😀" * 2001, "a\0b", "\ud800"):
            escaped = any(0xD800 <= ord(c) <= 0xDFFF for c in question)
            self.assert_error(self.client.post(PATH, content=json.dumps({"question": question}, ensure_ascii=escaped), headers={"Content-Type": "application/json"}), 400, "INVALID_REQUEST")

    def test_duplicate_keys_unknown_fields_invalid_json_and_utf8(self):
        for raw in (b'{"question":"one","question":"two"}', b'{', b'NaN',
                    b'{"question":"ok","allowedScopes":["PUBLIC"]}',
                    b'{"question":"ok","topK":10}', b'{"question":"\xff"}'):
            self.assert_error(self.client.post(PATH, content=raw, headers={"Content-Type": "application/json"}), 400, "INVALID_REQUEST")
        self.service.answer.assert_not_awaited()

    def test_content_type_encoding_and_size_limits(self):
        for headers in ({}, {"Content-Type": "text/plain"},
                        {"Content-Type": "application/json; charset=latin1"},
                        {"Content-Type": "application/json", "Content-Encoding": "gzip"}):
            self.assert_error(self.client.post(PATH, content='{"question":"ok"}', headers=headers), 415, "UNSUPPORTED_MEDIA_TYPE")
        self.assertEqual(self.client.post(PATH, content='{"question":"ok"}', headers={"Content-Type": "application/json; charset=utf-8"}).status_code, 200)
        self.assert_error(self.client.post(PATH, content=b' ' * 16385, headers={"Content-Type": "application/json"}), 413, "PAYLOAD_TOO_LARGE")

    def test_disabled_and_wrong_method_have_request_ids(self):
        self.assert_error(self.client.get(PATH), 405, "METHOD_NOT_ALLOWED")
        with patch.dict(os.environ, {"ENABLE_DEV_CHAT": "false"}):
            with TestClient(create_app(warm_models=False)) as client:
                self.assert_error(client.post(PATH, json={"question": "ok"}), 404, "NOT_FOUND")

    def test_invalid_demo_settings_fail_without_application_db_fallback(self):
        for value in ("", "dbname=ai_onboarding", "dbname=needle_test_unsafe", "malformed connection text"):
            with patch.dict(os.environ, {"ENABLE_DEV_CHAT": "true", "DEV_CHAT_DATABASE_URL": value}):
                with self.assertRaises(ValueError):
                    create_app(warm_models=False)

    def test_empty_sources_are_a_normal_result(self):
        self.service.answer.return_value = {"answer": "근거가 없습니다.", "sources": []}
        response = self.client.post(PATH, json={"question": "질문"})
        self.assertEqual(response.status_code, 200)
        self.assertEqual(response.json()["sources"], [])

    def test_duplicate_sources_are_removed(self):
        self.service.answer.return_value = {"answer": "답변", "sources": RESULT["sources"] * 2}
        self.assertEqual(len(self.client.post(PATH, json={"question": "질문"}).json()["sources"]), 1)

    def test_malformed_answers_and_sources_are_not_successes(self):
        for result in ({"answer": "", "sources": []}, {"answer": "답변", "sources": None},
                       {"answer": "답변", "sources": [{**RESULT["sources"][0], "source_location": "/private/sample.txt"}]}):
            self.service.answer.return_value = result
            self.assert_error(self.client.post(PATH, json={"question": "질문"}), 502, "INVALID_MODEL_RESPONSE")

    def test_pipeline_errors_hide_details_and_release_slot(self):
        for error, status, code in ((ChatError(503, "MODEL_UNAVAILABLE", "모델 연결 실패"), 503, "MODEL_UNAVAILABLE"),
                                    (psycopg.OperationalError("private password"), 503, "SEARCH_UNAVAILABLE"),
                                    (RuntimeError("private SQL"), 500, "INTERNAL_ERROR")):
            self.service.answer.side_effect = error
            response = self.client.post(PATH, json={"question": "질문"})
            self.assert_error(response, status, code)
            self.assertNotIn("private", response.text)
            self.assertFalse(self.service.active)


class AsyncDevChatTests(unittest.IsolatedAsyncioTestCase):
    async def test_invalid_embedding_dimensions_and_zero_vector_are_rejected(self):
        client = SearchClient("http://unused", "test-model")
        for vector in ([0.25] * 1023, [0.0] * 1024):
            with patch("app.services.embedding.EmbeddingClient.embed", new_callable=AsyncMock, return_value=vector):
                with self.assertRaises(ChatError) as result:
                    await client.embed("질문")
                self.assertEqual(result.exception.code, "INVALID_MODEL_RESPONSE")

    async def test_busy_rejects_concurrent_request_then_recovers(self):
        app = demo_app()
        entered, release = asyncio.Event(), asyncio.Event()

        async def slow_answer(*args):
            entered.set()
            await release.wait()
            return RESULT

        app.state.dev_chat.answer = slow_answer
        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
            first = asyncio.create_task(client.post(PATH, json={"question": "질문"}))
            await asyncio.wait_for(entered.wait(), 2)
            second = await client.post(PATH, json={"question": "질문"})
            self.assertEqual(second.status_code, 429)
            self.assertEqual(second.headers["Retry-After"], "5")
            release.set()
            self.assertEqual((await first).status_code, 200)
            self.assertEqual((await client.post(PATH, json={"question": "질문"})).status_code, 200)

    async def test_deadline_cancels_work_and_releases_slot(self):
        app = demo_app()
        app.state.dev_chat.deadline = 0.01
        cancelled = asyncio.Event()

        async def slow(*args):
            try:
                await asyncio.sleep(10)
            finally:
                cancelled.set()

        app.state.dev_chat.answer = slow
        async with httpx.AsyncClient(transport=httpx.ASGITransport(app=app), base_url="http://test") as client:
            response = await client.post(PATH, json={"question": "질문"})
        self.assertEqual(response.status_code, 504)
        self.assertTrue(cancelled.is_set())
        self.assertFalse(app.state.dev_chat.active)

    async def test_disconnect_cancels_pipeline(self):
        app = demo_app()
        entered, cancelled = asyncio.Event(), asyncio.Event()
        messages = asyncio.Queue()
        await messages.put({"type": "http.request", "body": b'{"question":"test"}', "more_body": False})

        async def slow(*args):
            entered.set()
            try:
                await asyncio.sleep(10)
            finally:
                cancelled.set()

        app.state.dev_chat.answer = slow
        sent = []

        async def send(message):
            sent.append(message)

        scope = {"type": "http", "asgi": {"version": "3.0"}, "http_version": "1.1", "method": "POST",
                 "scheme": "http", "path": PATH, "raw_path": PATH.encode(), "query_string": b"",
                 "headers": [(b"content-type", b"application/json")], "server": ("test", 80), "client": ("test", 1)}
        task = asyncio.create_task(app(scope, messages.get, send))
        await asyncio.wait_for(entered.wait(), 2)
        await messages.put({"type": "http.disconnect"})
        await asyncio.wait_for(task, 2)
        self.assertTrue(cancelled.is_set())
        self.assertFalse(app.state.dev_chat.active)

    async def test_model_errors_are_classified_by_stage(self):
        async def fail(error):
            raise error
        for error, code in ((httpx.ConnectError("private"), "SEARCH_UNAVAILABLE"),
                            (httpx.ReadTimeout("private"), "TIMEOUT"),
                            (RuntimeError("private"), "INVALID_MODEL_RESPONSE")):
            with self.assertRaises(ChatError) as result:
                await model_call(fail(error), "SEARCH_UNAVAILABLE")
            self.assertEqual(result.exception.code, code)
