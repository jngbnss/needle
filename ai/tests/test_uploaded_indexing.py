import asyncio
import json
import os
import unittest
from unittest.mock import AsyncMock, Mock, patch

import httpx
from fastapi.testclient import TestClient

from app.main import create_app
from app.internal_index import PATH
from app.services.uploaded_indexer import IndexContentConflict, IndexBusy


TOKEN = "index-test-token-" + "x" * 32
PAYLOAD = {"documentId": 1, "documentVersion": 1, "filename": "guide.txt",
           "content": "업로드 본문", "requestId": "index-request-1"}


class UploadedIndexApiTests(unittest.TestCase):
    def setUp(self):
        with patch.dict(os.environ, {"ENABLE_DOCUMENT_INDEXING": "true", "ENABLE_INTERNAL_CHAT": "false",
                                    "ENABLE_DEV_CHAT": "false", "AI_SERVICE_TOKEN": TOKEN,
                                    "DOCUMENT_INDEX_DATABASE_URL": "dbname=needle_documents_unit"}):
            self.app = create_app(warm_models=False)
        self.client = TestClient(self.app)
        self.addCleanup(self.client.close)
        self.indexer = AsyncMock(return_value=2)
        self.patcher = patch("app.internal_index.index_document_content", self.indexer)
        self.patcher.start()
        self.addCleanup(self.patcher.stop)

    def post(self, payload=None):
        return self.client.post(PATH, content=json.dumps(PAYLOAD if payload is None else payload),
                                headers={"X-AI-Service-Token": TOKEN, "Content-Type": "application/json"})

    def test_success_has_request_id_and_does_not_return_content(self):
        response = self.post()
        self.assertEqual(response.status_code, 200, response.text)
        self.assertEqual(response.json(), {"requestId": PAYLOAD["requestId"], "documentId": 1,
                                           "documentVersion": 1, "chunkCount": 2})
        self.assertEqual(response.headers["X-Request-ID"], PAYLOAD["requestId"])

    def test_authentication_precedes_body_parsing(self):
        response = self.client.post(PATH, content="invalid", headers={"X-AI-Service-Token": "wrong"})
        self.assertEqual(response.status_code, 401)
        self.indexer.assert_not_awaited()

    def test_invalid_payload_is_not_indexed(self):
        for changes in ({"documentId": True}, {"documentVersion": 0}, {"filename": "../guide.txt"},
                        {"filename": "guide.pdf"}, {"content": " \n"}, {"content": "a\0b"},
                        {"content": "\ud800"}, {"databaseUrl": "private"}, {"requestId": "bad/id"}):
            with self.subTest(changes=changes):
                self.assertEqual(self.post(dict(PAYLOAD, **changes)).status_code, 400)
        self.indexer.assert_not_awaited()

    def test_one_megabyte_limit_uses_utf8_bytes(self):
        self.assertEqual(self.post(dict(PAYLOAD, content="a" * (1024 * 1024))).status_code, 200)
        self.assertEqual(self.post(dict(PAYLOAD, content="가" * 400000)).status_code, 413)

    def test_busy_conflict_timeout_and_unknown_error_are_safe(self):
        for failure, expected in ((IndexBusy(), 429), (IndexContentConflict(), 409),
                                  (TimeoutError(), 504), (RuntimeError("private secret"), 502)):
            self.indexer.side_effect = failure
            response = self.post()
            self.assertEqual(response.status_code, expected, response.text)
            self.assertNotIn("private", response.text)
            self.assertNotIn(TOKEN, response.text)


class UploadedChatTests(unittest.TestCase):
    def setUp(self):
        with patch.dict(os.environ, {"ENABLE_INTERNAL_CHAT": "true", "ENABLE_DEV_CHAT": "false",
                                    "ENABLE_UPLOADED_CHAT": "true", "ENABLE_DOCUMENT_INDEXING": "false",
                                    "AI_SERVICE_TOKEN": TOKEN,
                                    "DOCUMENT_INDEX_DATABASE_URL": "dbname=needle_documents_unit"}):
            self.app = create_app(warm_models=False)
        self.service = self.app.state.uploaded_chat
        self.service.answer = AsyncMock(return_value={"answer": "업로드 문서 답변", "sources": []})
        self.client = TestClient(self.app)
        self.addCleanup(self.client.close)
        self.payload = {"question": "질문", "allowedScopes": ["UPLOADED"], "conversationHistory": [],
                        "requestId": "chat-1", "allowedDocuments": [{"documentId": 1, "documentVersion": 2}]}

    def post(self, payload):
        return self.client.post("/api/v1/chat", json=payload, headers={"X-AI-Service-Token": TOKEN})

    def test_uploaded_mode_passes_exact_ids_and_versions_to_search(self):
        response = self.post(self.payload)
        self.assertEqual(response.status_code, 200, response.text)
        self.assertEqual(self.service.answer.await_args.kwargs["allowed_documents"], self.payload["allowedDocuments"])

    def test_invalid_scope_and_references_are_rejected(self):
        for changes in ({"allowedScopes": ["DEPT:secret"]}, {"allowedDocuments": None},
                        {"allowedDocuments": [{"documentId": True, "documentVersion": 1}]},
                        {"allowedDocuments": [{"documentId": 1, "documentVersion": 0}]},
                        {"allowedDocuments": self.payload["allowedDocuments"] * 2}):
            response = self.post(dict(self.payload, **changes))
            self.assertIn(response.status_code, (400, 503), response.text)
        self.service.answer.assert_not_awaited()
