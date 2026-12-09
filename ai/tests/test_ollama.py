import os
import unittest
from unittest.mock import AsyncMock, Mock, patch

from app.services.ollama import OllamaClient


class OllamaConfigurationTests(unittest.TestCase):
    def test_default_and_custom_timeouts(self):
        with patch.dict(os.environ, {}, clear=True):
            self.assertEqual(OllamaClient.from_environment().timeout_seconds, 120)
        with patch.dict(os.environ, {"OLLAMA_CHAT_TIMEOUT_SECONDS": "180"}):
            self.assertEqual(OllamaClient.from_environment().timeout_seconds, 180)

    def test_rejects_invalid_timeout_configuration(self):
        for value in ("0", "-1", "241", "nan", "inf", "invalid"):
            with self.subTest(value=value), patch.dict(os.environ, {"OLLAMA_CHAT_TIMEOUT_SECONDS": value}):
                with self.assertRaises(ValueError):
                    OllamaClient.from_environment()


class OllamaRequestTests(unittest.IsolatedAsyncioTestCase):
    async def test_uses_configured_timeout_and_preserves_generation_options(self):
        response = Mock()
        response.json.return_value = {"response": " 답변 "}
        with patch("app.services.ollama.httpx.AsyncClient") as factory:
            client = AsyncMock()
            factory.return_value.__aenter__.return_value = client
            client.post.return_value = response
            result = await OllamaClient("http://ollama:11434/", "qwen3:8b", 180).generate("질문")
        factory.assert_called_once_with(timeout=180)
        client.post.assert_awaited_once_with("http://ollama:11434/api/generate", json={
            "model": "qwen3:8b", "prompt": "질문", "stream": False, "think": False,
            "keep_alive": "300s",
            "options": {"temperature": 0, "num_predict": 128},
        })
        self.assertEqual(result, "답변")

    async def test_empty_model_answer_is_rejected(self):
        response = Mock()
        response.json.return_value = {"response": " "}
        with patch("app.services.ollama.httpx.AsyncClient") as factory:
            client = AsyncMock()
            factory.return_value.__aenter__.return_value = client
            client.post.return_value = response
            with self.assertRaises(RuntimeError):
                await OllamaClient("http://unused", "test").generate("질문")
