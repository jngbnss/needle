import asyncio
import json
import os
import unittest
from unittest.mock import patch

import httpx
from fastapi.testclient import TestClient
from unittest.mock import AsyncMock, Mock

from app.main import create_app
from app.model_runtime import (
    ModelPreparationError, ModelPreparationTimeout, ModelRuntime,
    configured_runtime, idle_seconds,
    model_name,
)


class RuntimeConfigurationTests(unittest.TestCase):
    def test_untagged_models_and_registry_ports(self):
        self.assertEqual(model_name('bge-m3'), 'bge-m3:latest')
        self.assertEqual(model_name('qwen3:8b'), 'qwen3:8b')
        self.assertEqual(model_name('localhost:5000/team/chat'), 'localhost:5000/team/chat:latest')

    def test_disabled_by_default(self):
        with patch.dict(os.environ, {}, clear=True):
            self.assertIsNone(configured_runtime())
            self.assertEqual(idle_seconds(), 300)
        self.assertIsNone(configured_runtime(False))

    def test_invalid_limits_fail_early(self):
        for value in ('0', '-1', '86401', 'nan', 'forever'):
            with self.subTest(value=value), patch.dict(os.environ, {'OLLAMA_MODEL_IDLE_SECONDS': value}):
                with self.assertRaises(ValueError):
                    idle_seconds()
        for value in (0, -1, float('nan'), 1801):
            with self.assertRaises(ValueError):
                ModelRuntime('http://ollama', 'chat:latest', 'embed:latest', prepare_timeout=value)

    def test_lifespan_and_readiness_are_separate_from_liveness(self):
        runtime = Mock(keep_seconds=300, status='warming', error_code=None, preparation_seconds=None)
        runtime.is_ready = AsyncMock(return_value=False)
        runtime.close = AsyncMock()
        with patch('app.main.configured_runtime', return_value=runtime):
            app = create_app()
        with TestClient(app) as client:
            runtime.start.assert_called_once()
            self.assertEqual(client.get('/health').status_code, 200)
            response = client.get('/health/models')
            self.assertEqual(response.status_code, 503)
            self.assertEqual(response.json()['status'], 'warming')
            runtime.is_ready.return_value = True
            response = client.get('/health/models')
            self.assertEqual(response.status_code, 200)
            self.assertEqual(response.json()['status'], 'ready')
        runtime.close.assert_awaited_once()


class ModelRuntimeTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.loaded = set()
        self.posts = []
        self.failure = False
        self.capacity_one = False
        self.pause = None
        self.entered = asyncio.Event()
        self.runtime = ModelRuntime('http://ollama', 'chat:latest', 'embed:latest', keep_seconds=30)
        self.addAsyncCleanup(self.runtime.close)

        async def handle(request):
            if request.url.path == '/api/ps':
                return httpx.Response(200, json={'models': [{'name': name} for name in self.loaded]})
            data = json.loads(request.content)
            self.posts.append((request.url.path, data))
            if self.failure:
                return httpx.Response(503, json={'error': 'private model details'})
            if self.pause:
                self.entered.set()
                await self.pause.wait()
            if self.capacity_one:
                self.loaded.clear()
            self.loaded.add(data['model'])
            body = {'done': True} if request.url.path == '/api/generate' else {'embeddings': [[0.25] * 1024]}
            return httpx.Response(200, json=body)

        original_client = httpx.AsyncClient
        transport = httpx.MockTransport(handle)
        client_patch = patch('app.model_runtime.httpx.AsyncClient',
                             side_effect=lambda **kwargs: original_client(transport=transport, **kwargs))
        client_patch.start()
        self.addCleanup(client_patch.stop)

    async def test_preloads_both_then_applies_idle_expiry(self):
        await self.runtime.ensure_ready()
        self.assertEqual(self.runtime.status, 'ready')
        self.assertEqual(self.loaded, {'chat:latest', 'embed:latest'})
        self.assertEqual([data['keep_alive'] for _, data in self.posts], ['630s', '630s', '30s', '30s'])
        self.assertEqual(self.posts[0][1]['prompt'], '')
        self.assertIs(self.posts[0][1]['stream'], False)

    async def test_warm_request_refreshes_both_idle_timers(self):
        await self.runtime.ensure_ready()
        count = len(self.posts)
        await self.runtime.ensure_ready()
        self.assertEqual(len(self.posts), count + 2)
        self.assertEqual([data['keep_alive'] for _, data in self.posts[count:]], ['30s', '30s'])

    async def test_idle_unloaded_models_are_prepared_again(self):
        await self.runtime.ensure_ready()
        self.loaded.clear()
        self.assertFalse(await self.runtime.is_ready())
        self.assertEqual(self.runtime.status, 'unloaded')
        await self.runtime.ensure_ready()
        self.assertEqual(len(self.posts), 8)

    async def test_capacity_failure_is_not_reported_as_ready(self):
        self.capacity_one = True
        with self.assertRaises(ModelPreparationError):
            await self.runtime.ensure_ready()
        self.assertEqual(self.runtime.status, 'failed')
        self.assertFalse(await self.runtime.is_ready())
        self.assertEqual(len(self.posts), 2)

    async def test_failure_hides_server_details(self):
        self.failure = True
        with self.assertRaisesRegex(ModelPreparationError, '^MODELS_NOT_READY$'):
            await self.runtime.ensure_ready()
        self.assertEqual(self.runtime.status, 'failed')

    async def test_prepare_timeout_is_bounded(self):
        self.pause = asyncio.Event()
        self.runtime.prepare_timeout = 0.01
        with self.assertRaises(ModelPreparationTimeout):
            await self.runtime.ensure_ready()
        self.assertEqual(self.runtime.error_code, 'MODEL_PREPARATION_TIMEOUT')

    async def test_two_waiters_share_preparation(self):
        self.pause = asyncio.Event()
        first = asyncio.create_task(self.runtime.ensure_ready())
        await self.entered.wait()
        second = asyncio.create_task(self.runtime.ensure_ready())
        await asyncio.sleep(0)
        self.pause.set()
        await asyncio.gather(first, second)
        self.assertEqual(len(self.posts), 4)

    async def test_cancelled_question_does_not_cancel_shared_preparation(self):
        self.pause = asyncio.Event()
        waiter = asyncio.create_task(self.runtime.ensure_ready())
        await self.entered.wait()
        waiter.cancel()
        with self.assertRaises(asyncio.CancelledError):
            await waiter
        self.assertFalse(self.runtime.task.cancelled())
        self.pause.set()
        await self.runtime.task
        self.assertTrue(await self.runtime.is_ready())
