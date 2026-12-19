import asyncio
import json
import os
import unittest
from unittest.mock import AsyncMock, patch

import httpx
from fastapi.testclient import TestClient

from app.dev_chat import ChatError, PATH as DEV_PATH
from app.internal_chat import PATH
from app.main import create_app


TOKEN = 'test-only-internal-service-token-0123456789'
PAYLOAD = {'question': '식대는?', 'allowedScopes': ['PUBLIC'],
           'conversationHistory': [], 'requestId': 'spring-request:001'}
RESULT = {'answer': '12,345원', 'sources': []}


class InternalChatTests(unittest.TestCase):
    def setUp(self):
        with patch.dict(os.environ, {'ENABLE_DEV_CHAT': 'true', 'ENABLE_INTERNAL_CHAT': 'true',
                                     'DEV_CHAT_DATABASE_URL': 'dbname=needle_demo_unit', 'AI_SERVICE_TOKEN': TOKEN}):
            self.app = create_app(warm_models=False)
        self.service = self.app.state.dev_chat
        self.service.answer = AsyncMock(return_value=RESULT)
        self.client = TestClient(self.app)
        self.addCleanup(self.client.close)

    def post(self, data=None, **kwargs):
        return self.client.post(PATH, content=json.dumps(PAYLOAD if data is None else data),
                                headers={'X-AI-Service-Token': TOKEN, 'Content-Type': 'application/json'}, **kwargs)

    def assert_error(self, response, status, code):
        self.assertEqual(response.status_code, status, response.text)
        body = response.json()
        self.assertEqual(body['error']['code'], code)
        self.assertEqual(body['requestId'], response.headers['X-Request-ID'])
        self.assertNotIn('answer', body)
        self.assertNotIn(TOKEN, response.text)

    def test_success_preserves_id_and_trims_question(self):
        response = self.post(dict(PAYLOAD, question=' \u3000식대는?\n'))
        self.assertEqual(response.status_code, 200, response.text)
        self.assertEqual(response.json(), dict(RESULT, requestId=PAYLOAD['requestId']))
        self.assertEqual(response.headers['X-Request-ID'], PAYLOAD['requestId'])
        self.assertEqual(self.service.answer.await_args.args[0], '식대는?')

    def test_authentication_happens_before_json_or_model_work(self):
        for token in ('', 'wrong', 'x' * 512):
            response = self.client.post(PATH, content='not-json', headers={'X-AI-Service-Token': token})
            self.assert_error(response, 401, 'UNAUTHENTICATED')
        self.service.answer.assert_not_awaited()

    def test_required_fields_and_unknown_fields(self):
        for key in PAYLOAD:
            data = dict(PAYLOAD)
            del data[key]
            self.assert_error(self.post(data), 400, 'INVALID_REQUEST')
        for key in ('topK', 'databaseUrl', 'userId'):
            self.assert_error(self.post(dict(PAYLOAD, **{key: 'unexpected'})), 400, 'INVALID_REQUEST')
        self.service.answer.assert_not_awaited()

    def test_valid_id_survives_other_validation_errors(self):
        response = self.post(dict(PAYLOAD, question=''))
        self.assert_error(response, 400, 'INVALID_REQUEST')
        self.assertEqual(response.json()['requestId'], PAYLOAD['requestId'])

    def test_invalid_request_ids_get_generated_ids(self):
        for request_id in ('', 'x' * 65, '공격', 'req\n', 'req/id', None, 123, True):
            response = self.post(dict(PAYLOAD, requestId=request_id))
            self.assert_error(response, 400, 'INVALID_REQUEST')
            self.assertNotEqual(response.json()['requestId'], request_id)

    def test_question_validation_uses_shared_contract(self):
        for question in ('', ' \u0085\u3000', 'x' * 2001, 'bad\0', '\ud800', None, 4, True, []):
            self.assert_error(self.post(dict(PAYLOAD, question=question)), 400, 'INVALID_REQUEST')
        self.assertEqual(self.post(dict(PAYLOAD, question='😀' * 2000)).status_code, 200)
        self.assertEqual(self.post(dict(PAYLOAD, question=' ' + '가' * 2000 + '\n')).status_code, 200)

    def test_history_is_required_empty_array(self):
        for history in (None, {}, '', False, [{'role': 'user', 'content': 'hi'}]):
            self.assert_error(self.post(dict(PAYLOAD, conversationHistory=history)), 400, 'INVALID_REQUEST')
        self.service.answer.assert_not_awaited()

    def test_invalid_scopes_rejected_before_model(self):
        for scopes in (None, 'PUBLIC', [None], [True], [''], ['*'], ['public'],
                       ['PUBLIC\n'], ['DEPT:'], ['TEAM:개발'], ['DEPT:A B'], ['x' * 129], ['PUBLIC'] * 65):
            self.assert_error(self.post(dict(PAYLOAD, allowedScopes=scopes)), 400, 'INVALID_REQUEST')
        self.service.answer.assert_not_awaited()

    def test_empty_scopes_are_forbidden(self):
        self.assert_error(self.post(dict(PAYLOAD, allowedScopes=[])), 403, 'FORBIDDEN')
        self.service.answer.assert_not_awaited()

    def test_public_duplicates_within_limit_are_allowed(self):
        self.assertEqual(self.post(dict(PAYLOAD, allowedScopes=['PUBLIC'] * 64)).status_code, 200)

    def test_private_scopes_fail_closed_even_when_public_included(self):
        for scopes in (['DEPT:DEV'], ['TEAM:AI'], ['PUBLIC', 'TEAM:AI']):
            self.assert_error(self.post(dict(PAYLOAD, allowedScopes=scopes)), 503, 'NOT_READY')
        self.service.answer.assert_not_awaited()

    def test_duplicate_keys_and_nonstandard_json(self):
        for body in ('{"question":"a","question":"b"}', '{"question":NaN}', '[]', '{}', '{'):
            response = self.client.post(PATH, content=body,
                                        headers={'Content-Type': 'application/json', 'X-AI-Service-Token': TOKEN})
            self.assert_error(response, 400, 'INVALID_REQUEST')

    def test_internal_body_limit_and_media_type(self):
        response = self.client.post(PATH, content=b'x' * (32 * 1024 + 1),
                                    headers={'Content-Type': 'application/json', 'X-AI-Service-Token': TOKEN})
        self.assert_error(response, 413, 'PAYLOAD_TOO_LARGE')
        response = self.client.post(PATH, content='{}', headers={'X-AI-Service-Token': TOKEN})
        self.assert_error(response, 415, 'UNSUPPORTED_MEDIA_TYPE')
        # A valid request above the dev endpoint's 16 KiB cap is allowed internally.
        content = json.dumps(PAYLOAD) + ' ' * (20 * 1024)
        response = self.client.post(PATH, content=content,
                                    headers={'Content-Type': 'application/json', 'X-AI-Service-Token': TOKEN})
        self.assertEqual(response.status_code, 200, response.text)

    def test_internal_and_dev_paths_share_busy_slot(self):
        self.service.active = True
        for response in (self.post(), self.client.post(DEV_PATH, json={'question': 'meal'})):
            self.assert_error(response, 429, 'BUSY')
            self.assertEqual(response.headers['Retry-After'], '5')
        self.service.answer.assert_not_awaited()

    def test_model_error_keeps_request_id_and_releases_slot(self):
        self.service.answer.side_effect = ChatError(503, 'MODEL_UNAVAILABLE', '모델 연결 실패')
        response = self.post()
        self.assert_error(response, 503, 'MODEL_UNAVAILABLE')
        self.assertEqual(response.json()['requestId'], PAYLOAD['requestId'])
        self.assertFalse(self.service.active)

    def test_answer_deadline_keeps_internal_id(self):
        async def slow(*args):
            await asyncio.sleep(0.1)
        self.service.deadline = 0.02
        self.service.answer.side_effect = slow
        response = self.post()
        self.assert_error(response, 504, 'TIMEOUT')
        self.assertEqual(response.json()['requestId'], PAYLOAD['requestId'])
        self.assertFalse(self.service.active)

    def test_wrong_method_is_contract_json(self):
        self.assert_error(self.client.get(PATH), 405, 'METHOD_NOT_ALLOWED')

    def test_body_read_timeout_skips_answer_and_keeps_slot_free(self):
        self.service.deadline = 0.02

        async def exercise():
            async def body():
                yield b'{'
                await asyncio.sleep(0.2)
                yield b'}'
            async with httpx.AsyncClient(transport=httpx.ASGITransport(app=self.app), base_url='http://test') as client:
                return await client.post(PATH, content=body(),
                                         headers={'Content-Type': 'application/json', 'X-AI-Service-Token': TOKEN})

        self.assert_error(asyncio.run(exercise()), 504, 'TIMEOUT')
        self.service.answer.assert_not_awaited()
        self.assertFalse(self.service.active)

    def test_disconnect_during_body_read_does_not_start_model(self):
        async def exercise():
            sent = []
            scope = {'type': 'http', 'asgi': {'version': '3.0'}, 'http_version': '1.1',
                     'method': 'POST', 'scheme': 'http', 'path': PATH, 'raw_path': PATH.encode(),
                     'query_string': b'', 'root_path': '', 'client': ('127.0.0.1', 1234),
                     'server': ('test', 80), 'headers': [(b'content-type', b'application/json'),
                                                       (b'x-ai-service-token', TOKEN.encode())]}
            async def receive():
                return {'type': 'http.disconnect'}
            async def send(message):
                sent.append(message)
            await self.app(scope, receive, send)
            return sent

        sent = asyncio.run(exercise())
        self.assertEqual(sent[0]['status'], 499)
        self.service.answer.assert_not_awaited()
        self.assertFalse(self.service.active)

    def test_openapi_documents_request_response_and_service_auth(self):
        schema = self.client.get('/openapi.json').json()
        operation = schema['paths'][PATH]['post']
        request = operation['requestBody']['content']['application/json']['schema']
        # 샘플 계약을 유지하면서 업로드 문서 계약이 별도 분기로 추가됐다.
        sample, uploaded = request['oneOf']
        self.assertEqual(set(sample['required']), set(PAYLOAD))
        self.assertFalse(sample['additionalProperties'])
        self.assertEqual(set(uploaded['required']), set(PAYLOAD) | {'allowedDocuments'})
        self.assertFalse(uploaded['additionalProperties'])
        self.assertEqual(operation['security'], [{'AIServiceToken': []}])
        self.assertEqual(schema['components']['securitySchemes']['AIServiceToken']['name'], 'X-AI-Service-Token')
        self.assertIn('401', operation['responses'])
        self.assertNotIn(TOKEN, json.dumps(schema))


class InternalChatConfigurationTests(unittest.TestCase):
    def test_disabled_route_without_token(self):
        with patch.dict(os.environ, {'ENABLE_INTERNAL_CHAT': 'false', 'ENABLE_DEV_CHAT': 'false', 'AI_SERVICE_TOKEN': ''}):
            app = create_app(warm_models=False)
        with TestClient(app) as client:
            response = client.post(PATH, json=PAYLOAD)
            self.assertEqual(response.status_code, 404)
            self.assertEqual(response.json()['error']['code'], 'NOT_FOUND')

    def test_invalid_configuration_fails_startup(self):
        cases = ({'ENABLE_INTERNAL_CHAT': 'yes'},
                 {'AI_SERVICE_TOKEN': ''}, {'AI_SERVICE_TOKEN': 'short'},
                 {'AI_SERVICE_TOKEN': ' ' * 32}, {'AI_SERVICE_TOKEN': '가' * 32},
                 {'ENABLE_DEV_CHAT': 'false'})
        for overrides in cases:
            env = {'ENABLE_DEV_CHAT': 'true', 'ENABLE_INTERNAL_CHAT': 'true',
                   'DEV_CHAT_DATABASE_URL': 'dbname=needle_demo_unit', 'AI_SERVICE_TOKEN': TOKEN, **overrides}
            with self.subTest(overrides=overrides), patch.dict(os.environ, env):
                with self.assertRaises(ValueError):
                    create_app(warm_models=False)
