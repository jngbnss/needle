import os
import unittest
from unittest.mock import AsyncMock, Mock, patch

import psycopg
from psycopg.conninfo import conninfo_to_dict

from app.services.document_indexer import IndexedChunk, save_document_chunks
from app.services.document_searcher import search_documents, search_similar_chunks
from app.services.embedding import EmbeddingClient


class SearchDocumentsTests(unittest.IsolatedAsyncioTestCase):
    async def test_embeds_question_and_returns_search_results(self):
        client = Mock(spec=EmbeddingClient)
        vector = [0.25] * 1024
        client.embed = AsyncMock(return_value=vector)
        results = [{"document_id": 7, "chunk_text": "식대 안내"}]
        with patch(
            "app.services.document_searcher.search_similar_chunks",
            new_callable=AsyncMock,
            return_value=results,
        ) as search:
            actual = await search_documents("식대 얼마야?", "test-db", client, 3)
        self.assertEqual(actual, results)
        client.embed.assert_awaited_once_with("식대 얼마야?")
        search.assert_awaited_once_with(
            database_url="test-db", question_embedding=vector, top_k=3
        )

    async def test_rejects_blank_question_before_calling_model(self):
        client = Mock(spec=EmbeddingClient)
        client.embed = AsyncMock()
        for question in ("", " \n "):
            with self.assertRaises(ValueError):
                await search_documents(question, "unused", client)
        client.embed.assert_not_awaited()

    async def test_rejects_invalid_k_before_model_or_database(self):
        client = Mock(spec=EmbeddingClient)
        client.embed = AsyncMock()
        for top_k in (0, -1):
            with self.assertRaises(ValueError):
                await search_documents("식대?", "unused", client, top_k)
            with self.assertRaises(ValueError):
                await search_similar_chunks("unused", [0.25] * 1024, top_k)
        client.embed.assert_not_awaited()

    async def test_embedding_failure_does_not_call_database(self):
        client = Mock(spec=EmbeddingClient)
        client.embed = AsyncMock(side_effect=RuntimeError("model failed"))
        with patch(
            "app.services.document_searcher.search_similar_chunks",
            new_callable=AsyncMock,
        ) as search:
            with self.assertRaises(RuntimeError):
                await search_documents("식대?", "unused", client)
        search.assert_not_awaited()

    async def test_rejects_invalid_dimensions_before_database(self):
        for size in (0, 1023, 1025):
            with self.assertRaisesRegex(ValueError, "1024"):
                await search_similar_chunks("unused", [0.25] * size)


class SearchDatabaseTests(unittest.IsolatedAsyncioTestCase):
    """검색 순서와 LIMIT은 가짜 DB 대신 전용 PostgreSQL에서 확인한다."""

    async def asyncSetUp(self):
        self.database_url = os.getenv("NEEDLE_TEST_DATABASE_URL")
        if not self.database_url:
            self.skipTest("NEEDLE_TEST_DATABASE_URL에 전용 테스트 DB를 설정하세요.")
        name = conninfo_to_dict(self.database_url).get("dbname", "")
        if not name.startswith("needle_test_"):
            raise ValueError("needle_test_ 전용 DB만 허용합니다.")
        self.connection = await psycopg.AsyncConnection.connect(
            self.database_url, autocommit=True
        )
        self.addAsyncCleanup(self.connection.close)
        cursor = await self.connection.execute("SELECT count(*) FROM ai.document_chunks")
        if (await cursor.fetchone())[0] != 0:
            raise ValueError("검색 통합 테스트는 비어 있는 전용 테스트 DB가 필요합니다.")
        self.addAsyncCleanup(self.remove_chunks)

    async def run_search(self, top_k=5):
        return await search_similar_chunks(
            self.database_url, [1.0] + [0.0] * 1023, top_k
        )

    async def test_returns_empty_when_no_documents(self):
        self.assertEqual(await self.run_search(), [])

    async def test_ranks_by_distance_and_limits_results(self):
        chunks = [
            IndexedChunk(
                document_id=9000 + order, document_version=1, chunk_order=0,
                chunk_text=f"sample {order}", source_location=f"sample:{order}",
                model_name="test", embedding=vector,
            )
            for order, vector in enumerate([
                [-1.0] + [0.0] * 1023,
                [1.0, 1.0] + [0.0] * 1022,
                [1.0] + [0.0] * 1023,
            ])
        ]
        await save_document_chunks(self.database_url, chunks)
        rows = await self.run_search(2)
        self.assertEqual([row["document_id"] for row in rows], [9002, 9001])
        self.assertAlmostEqual(rows[0]["distance"], 0)
        self.assertLess(rows[0]["distance"], rows[1]["distance"])
        self.assertEqual(rows[0]["chunk_text"], "sample 2")
        self.assertEqual(rows[0]["source_location"], "sample:2")
        self.assertEqual(len(await self.run_search(5)), 3)

    async def remove_chunks(self):
        await self.connection.execute(
            "DELETE FROM ai.document_chunks WHERE document_id BETWEEN 9000 AND 9002"
        )
