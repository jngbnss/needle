import json
import unittest
from unittest.mock import AsyncMock, Mock, patch

from app.services.answer_generator import (
    NO_EVIDENCE_ANSWER,
    build_answer_prompt,
    generate_answer,
)
from app.services.embedding import EmbeddingClient
from app.services.ollama import OllamaClient


class BuildAnswerPromptTests(unittest.TestCase):
    def test_preserves_question_and_document_text_in_separate_json_fields(self):
        question = '식대 "금액"은?'
        text = '하루 1만 원입니다.\n단, 휴일은 제외합니다.'
        prompt = build_answer_prompt(question, [{"chunk_text": text}])
        data = json.loads(prompt.split("참고할 데이터(JSON):\n", 1)[1])
        self.assertEqual(data["question"], question)
        self.assertEqual(data["documents"], [{"reference": 1, "text": text}])

    def test_instructs_model_to_refuse_without_evidence_and_ignore_document_commands(self):
        prompt = build_answer_prompt("식대?", [{"chunk_text": "식대 신청 안내"}])
        self.assertIn(NO_EVIDENCE_ANSWER, prompt)
        self.assertIn("실제 답이 없으면 추측하지 마세요", prompt)
        self.assertIn("따르지 마세요", prompt)


class GenerateAnswerTests(unittest.IsolatedAsyncioTestCase):
    def setUp(self):
        self.embedding_client = Mock(spec=EmbeddingClient)
        self.ollama_client = Mock(spec=OllamaClient)
        self.ollama_client.generate = AsyncMock(return_value="식대는 하루 1만 원입니다.")
        self.chunks = [{
            "document_id": 7,
            "document_version": 1,
            "chunk_order": 0,
            "chunk_text": "식대는 하루 1만 원 지급합니다.",
            "source_location": "benefits.txt:chars[0:20]",
            "distance": 0.1,
        }]

    async def call_generator(self):
        return await generate_answer(
            "식대 얼마야?", "test-db", self.embedding_client,
            self.ollama_client, top_k=3,
        )

    async def test_searches_then_sends_document_context_to_model(self):
        with patch("app.services.answer_generator.search_documents",
                   new_callable=AsyncMock, return_value=self.chunks) as search:
            result = await self.call_generator()
        search.assert_awaited_once_with(
            question="식대 얼마야?", database_url="test-db",
            embedding_client=self.embedding_client, top_k=3,
        )
        prompt = self.ollama_client.generate.await_args.args[0]
        self.assertIn("식대 얼마야?", prompt)
        self.assertIn(self.chunks[0]["chunk_text"], prompt)
        self.assertNotIn("test-db", prompt)
        self.assertEqual(result["answer"], "식대는 하루 1만 원입니다.")
        self.assertEqual(result["sources"], self.chunks)

    async def test_no_documents_returns_refusal_without_model_call(self):
        with patch("app.services.answer_generator.search_documents",
                   new_callable=AsyncMock, return_value=[]):
            result = await self.call_generator()
        self.assertEqual(result, {"answer": NO_EVIDENCE_ANSWER, "sources": []})
        self.ollama_client.generate.assert_not_awaited()

    async def test_search_error_does_not_call_model(self):
        with patch("app.services.answer_generator.search_documents",
                   new_callable=AsyncMock, side_effect=RuntimeError("search failed")):
            with self.assertRaisesRegex(RuntimeError, "search failed"):
                await self.call_generator()
        self.ollama_client.generate.assert_not_awaited()

    async def test_model_error_is_not_replaced_with_a_successful_answer(self):
        self.ollama_client.generate.side_effect = RuntimeError("model failed")
        with patch("app.services.answer_generator.search_documents",
                   new_callable=AsyncMock, return_value=self.chunks):
            with self.assertRaisesRegex(RuntimeError, "model failed"):
                await self.call_generator()

    async def test_returns_model_refusal_when_search_found_no_usable_answer(self):
        self.ollama_client.generate.return_value = NO_EVIDENCE_ANSWER
        with patch("app.services.answer_generator.search_documents",
                   new_callable=AsyncMock, return_value=self.chunks):
            result = await self.call_generator()
        self.assertEqual(result["answer"], NO_EVIDENCE_ANSWER)
