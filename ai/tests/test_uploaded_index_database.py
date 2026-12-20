import os
import unittest
from pathlib import Path
from unittest.mock import AsyncMock, Mock

import psycopg
from psycopg.conninfo import conninfo_to_dict

from app.services.uploaded_indexer import index_uploaded_document, IndexContentConflict, IndexBusy
from app.services.document_searcher import search_uploaded_documents


class UploadedIndexDatabaseTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.url = os.getenv("DOCUMENT_INDEX_TEST_DATABASE_URL")
        if not self.url:
            self.skipTest("업로드 문서 전용 PostgreSQL 테스트 DB 미설정")
        if not conninfo_to_dict(self.url).get("dbname", "").startswith("needle_documents_test_"):
            raise ValueError("needle_documents_test_ 전용 DB만 허용합니다.")
        self.db = await psycopg.AsyncConnection.connect(self.url, autocommit=True)
        self.addAsyncCleanup(self.db.close)
        await self.db.execute("TRUNCATE ai.document_chunks, ai.document_index_jobs, ai.document_tombstones RESTART IDENTITY")
        self.embedding = Mock()
        self.embedding.model = "test-model"
        self.embedding.embed = AsyncMock(return_value=[0.25] * 1024)

    async def index(self, text="문서 본문", version=1, document_id=1):
        return await index_uploaded_document(text, "guide.txt", document_id, version, self.url, self.embedding)

    async def test_retry_reuses_completed_index_without_embedding_again(self):
        count = await self.index()
        self.assertEqual(await self.index(), count)
        self.assertEqual(self.embedding.embed.await_count, 1)
        with self.assertRaises(IndexContentConflict):
            await self.index(text="다른 내용")
        cursor = await self.db.execute("SELECT count(*) FROM ai.document_chunks")
        self.assertEqual((await cursor.fetchone())[0], 1)

    async def test_embedding_failure_writes_no_partial_index(self):
        self.embedding.embed.side_effect = [([0.25] * 1024), RuntimeError("failed")]
        with self.assertRaises(RuntimeError):
            await self.index(text="가" * 1000)
        for table in ("ai.document_chunks", "ai.document_index_jobs"):
            cursor = await self.db.execute("SELECT count(*) FROM " + table)
            self.assertEqual((await cursor.fetchone())[0], 0)

    async def test_db_lock_blocks_another_worker(self):
        async with self.db.transaction():
            await self.db.execute("SELECT pg_advisory_xact_lock(1)")
            with self.assertRaises(IndexBusy):
                await self.index()
        self.embedding.embed.assert_not_awaited()

    async def test_search_returns_only_explicit_completed_document_versions(self):
        await self.index(version=1)
        await self.index(text="최신 본문", version=2)
        await self.index(text="다른 문서", document_id=2)
        rows = await search_uploaded_documents("질문", self.url, self.embedding,
                                               [{"documentId": 1, "documentVersion": 2}])
        self.assertEqual(len(rows), 1)
        self.assertEqual(rows[0]["document_version"], 2)
        self.assertEqual(rows[0]["chunk_text"], "최신 본문")

    async def test_purge_removes_all_versions_and_blocks_late_indexing(self):
        from app.services.uploaded_indexer import purge_uploaded_document, DocumentPurged
        await self.index(version=1)
        await self.index(version=2)
        await purge_uploaded_document(1,self.url)
        await purge_uploaded_document(1,self.url)
        for table in ("ai.document_chunks","ai.document_index_jobs"):
            cursor=await self.db.execute("SELECT count(*) FROM "+table+" WHERE document_id=1")
            self.assertEqual((await cursor.fetchone())[0],0)
        with self.assertRaises(DocumentPurged): await self.index(version=3)

    async def test_irrelevant_chunks_are_filtered_before_generation(self):
        await self.index()
        self.embedding.embed.return_value=[-0.25]*1024
        rows=await search_uploaded_documents("무관한 질문",self.url,self.embedding,[{"documentId":1,"documentVersion":1}])
        self.assertEqual(rows,[])
