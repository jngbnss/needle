import unittest
from unittest.mock import AsyncMock, Mock, patch

from app.services.answer_generator import generate_answer
from app.dev_chat import public_result


class DocumentBoundaryTests(unittest.IsolatedAsyncioTestCase):
    async def test_wrong_document_or_old_version_is_not_sent_to_model(self):
        model = Mock()
        model.generate = AsyncMock(return_value="표시하면 안 되는 답변")
        allowed = [{"documentId": 1, "documentVersion": 2}]
        for document_id, version in ((1, 1), (99, 2)):
            chunk = {"document_id": document_id, "document_version": version, "chunk_order": 0,
                     "chunk_text": "허용되지 않은 본문", "source_location": "guide.txt:chars[0:10]"}
            with patch("app.services.answer_generator.search_uploaded_documents", AsyncMock(return_value=[chunk])):
                with self.assertRaises(ValueError):
                    await generate_answer("질문", "db", Mock(), model, allowed_documents=allowed)
        model.generate.assert_not_awaited()

    async def test_public_response_rechecks_source_versions(self):
        chunk = {"document_id": 1, "document_version": 1, "chunk_order": 0,
                 "chunk_text": "구버전 본문", "source_location": "guide.txt:chars[0:10]"}
        with self.assertRaises(ValueError):
            public_result({"answer": "답변", "sources": [chunk]}, "request-1",
                          [{"documentId": 1, "documentVersion": 2}])
        result = public_result({"answer": "답변", "sources": [chunk]}, "request-1",
                               [{"documentId": 1, "documentVersion": 1}])
        self.assertEqual(result["sources"][0]["documentVersion"], 1)
