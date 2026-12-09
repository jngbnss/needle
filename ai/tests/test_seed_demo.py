import os
from pathlib import Path
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import AsyncMock, Mock

import psycopg
from psycopg.conninfo import conninfo_to_dict

from app.seed_demo import SAMPLES, seed_demo
from app.services.embedding import EmbeddingClient


class SeedSafetyTests(unittest.IsolatedAsyncioTestCase):
    async def test_refuses_application_database_before_connecting(self):
        client = Mock(spec=EmbeddingClient)
        with self.assertRaises(ValueError):
            await seed_demo("dbname=ai_onboarding", client)


class SeedDatabaseTests(unittest.IsolatedAsyncioTestCase):
    async def asyncSetUp(self):
        self.url = os.getenv("NEEDLE_DEMO_TEST_DATABASE_URL")
        if not self.url:
            self.skipTest("NEEDLE_DEMO_TEST_DATABASE_URL에 별도 샘플 테스트 DB를 설정하세요.")
        if not conninfo_to_dict(self.url).get("dbname", "").startswith("needle_demo_test_"):
            raise ValueError("needle_demo_test_ 전용 DB만 허용합니다.")
        self.db = await psycopg.AsyncConnection.connect(self.url, autocommit=True)
        self.addAsyncCleanup(self.db.close)
        cursor = await self.db.execute("SELECT count(*) FROM ai.document_chunks")
        if (await cursor.fetchone())[0]:
            raise ValueError("비어 있는 테스트 DB가 필요합니다.")
        self.addAsyncCleanup(self.clean_rows)
        self.client = Mock(spec=EmbeddingClient)
        self.client.model = "bge-m3:latest"
        self.client.embed = AsyncMock(return_value=[0.25] * 1024)

    async def clean_rows(self):
        await self.db.execute("DELETE FROM ai.document_chunks WHERE document_id IN (900001, 900002)")

    async def rows(self):
        cursor = await self.db.execute("SELECT document_id, chunk_text FROM ai.document_chunks ORDER BY document_id")
        return await cursor.fetchall()

    async def test_repeated_seed_preserves_two_samples_without_reembedding(self):
        await seed_demo(self.url, self.client)
        first = await self.rows()
        self.assertEqual(len(first), 2)
        self.assertEqual(self.client.embed.await_count, 2)
        await seed_demo(self.url, self.client)
        self.assertEqual(await self.rows(), first)
        self.assertEqual(self.client.embed.await_count, 2)

    async def test_failed_reindex_keeps_existing_sample(self):
        await seed_demo(self.url, self.client)
        first = await self.rows()
        self.client.embed.side_effect = RuntimeError("model unavailable")
        with TemporaryDirectory() as directory:
            for _, filename in SAMPLES:
                (Path(directory) / filename).write_text("Changed demo sample", encoding="utf-8")
            with self.assertRaises(RuntimeError):
                await seed_demo(self.url, self.client, Path(directory))
        self.assertEqual(await self.rows(), first)
