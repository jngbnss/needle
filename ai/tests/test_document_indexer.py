import json
import os
import unittest
from dataclasses import replace
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import AsyncMock, Mock, call, patch

import psycopg
from psycopg.conninfo import conninfo_to_dict

from app.services.document_indexer import (
    IndexedChunk,
    index_text_document,
    save_document_chunks,
)
from app.services.embedding import EmbeddingClient


class SaveDocumentChunksTests(unittest.IsolatedAsyncioTestCase):
    """실제 PostgreSQL 검증. 이름이 needle_test_로 시작하는 전용 DB만 허용."""

    async def asyncSetUp(self) -> None:
        self.database_url = os.getenv("NEEDLE_TEST_DATABASE_URL")
        if not self.database_url:
            self.skipTest("NEEDLE_TEST_DATABASE_URL에 전용 테스트 DB를 설정하세요.")

        database_name = conninfo_to_dict(self.database_url).get("dbname", "")
        if not database_name.startswith("needle_test_"):
            raise ValueError("실제 데이터 보호: needle_test_ 전용 DB만 허용합니다.")

        self.connection = await psycopg.AsyncConnection.connect(
            self.database_url, autocommit=True
        )
        self.addAsyncCleanup(self.connection.close)
        self.chunk = IndexedChunk(
            document_id=42,
            document_version=1,
            chunk_order=0,
            chunk_text="신입사원 안내: '연차' 사용 방법",
            embedding=[0.25] * 1024,
            source_location="sample.txt:chars[0:20]",
            model_name="bge-m3:latest",
        )
        self.addAsyncCleanup(self.delete_test_chunks)

    async def delete_test_chunks(self) -> None:
        await self.connection.execute(
            "DELETE FROM ai.document_chunks WHERE document_id = %s",
            (self.chunk.document_id,),
        )

    async def stored_count(self) -> int:
        cursor = await self.connection.execute(
            "SELECT count(*) FROM ai.document_chunks WHERE document_id = %s",
            (self.chunk.document_id,),
        )
        return (await cursor.fetchone())[0]

    async def test_saves_chunk_embedding_and_metadata(self) -> None:
        # 별도 DB 연결로 조회해서 커밋된 값까지 확인.
        saved_count = await save_document_chunks(self.database_url, [self.chunk])

        cursor = await self.connection.execute(
            """
            SELECT document_id, document_version, chunk_order, chunk_text,
                   embedding::text, source_location, model_name
            FROM ai.document_chunks WHERE document_id = %s
            """,
            (self.chunk.document_id,),
        )
        rows = await cursor.fetchall()

        self.assertEqual(saved_count, 1)
        self.assertEqual(len(rows), 1)
        row = rows[0]
        self.assertEqual(row[:4], (42, 1, 0, self.chunk.chunk_text))
        self.assertEqual(json.loads(row[4]), self.chunk.embedding)
        self.assertEqual(row[5:], (self.chunk.source_location, self.chunk.model_name))

    async def test_rejects_duplicate_without_changing_original(self) -> None:
        await save_document_chunks(self.database_url, [self.chunk])

        with self.assertRaises(psycopg.errors.UniqueViolation):
            await save_document_chunks(self.database_url, [self.chunk])

        self.assertEqual(await self.stored_count(), 1)

    async def test_rejects_wrong_embedding_dimensions(self) -> None:
        for dimensions in (1023, 1025):
            with self.subTest(dimensions=dimensions):
                invalid_chunk = replace(self.chunk, embedding=[0.25] * dimensions)

                with self.assertRaisesRegex(ValueError, "1024"):
                    await save_document_chunks(self.database_url, [invalid_chunk])

        self.assertEqual(await self.stored_count(), 0)

    async def test_rolls_back_all_chunks_when_later_insert_fails(self) -> None:
        # 두 번째 행의 버전이 DB CHECK 제약을 위반하도록 구성.
        invalid_chunk = replace(self.chunk, chunk_order=1, document_version=0)

        with self.assertRaises(psycopg.errors.CheckViolation):
            await save_document_chunks(
                self.database_url, [self.chunk, invalid_chunk]
            )

        # 첫 번째 행도 저장되지 않아야 전체 롤백 성공.
        self.assertEqual(await self.stored_count(), 0)


class IndexTextDocumentTests(unittest.IsolatedAsyncioTestCase):
    async def test_reads_chunks_embeds_and_passes_metadata_to_storage(self) -> None:
        # 파일 읽기·청킹은 실제 실행. 모델·저장만 가짜 객체로 대체.
        text = "가" * 1500
        vectors = [[value] * 1024 for value in (0.25, 0.5, 0.75)]
        client = Mock(spec=EmbeddingClient)
        client.model = "bge-m3:latest"
        client.embed = AsyncMock(side_effect=vectors)

        with TemporaryDirectory() as directory:
            file_path = Path(directory) / "sample.txt"
            file_path.write_text(text, encoding="utf-8")

            with patch(
                "app.services.document_indexer.save_document_chunks",
                new_callable=AsyncMock,
                return_value=3,
            ) as save:
                saved_count = await index_text_document(
                    file_path, 42, 2, "unused-in-unit-test", client
                )

        self.assertEqual(saved_count, 3)
        client.embed.assert_has_awaits(
            [call(text[0:800]), call(text[680:1480]), call(text[1360:1500])]
        )
        self.assertEqual(client.embed.await_count, 3)
        expected_chunks = [
            IndexedChunk(
                document_id=42,
                document_version=2,
                chunk_order=order,
                chunk_text=text[start:end],
                embedding=vectors[order],
                source_location=f"sample.txt:chars[{start}:{end}]",
                model_name=client.model,
            )
            for order, (start, end) in enumerate(
                [(0, 800), (680, 1480), (1360, 1500)]
            )
        ]
        save.assert_awaited_once_with("unused-in-unit-test", expected_chunks)

    async def test_does_not_save_when_embedding_fails_after_first_chunk(self) -> None:
        client = Mock(spec=EmbeddingClient)
        client.model = "bge-m3:latest"
        client.embed = AsyncMock(
            side_effect=[[0.25] * 1024, RuntimeError("임베딩 생성 실패")]
        )

        with TemporaryDirectory() as directory:
            file_path = Path(directory) / "sample.txt"
            file_path.write_text("가" * 1500, encoding="utf-8")

            with patch(
                "app.services.document_indexer.save_document_chunks",
                new_callable=AsyncMock,
            ) as save:
                with self.assertRaisesRegex(RuntimeError, "임베딩 생성 실패"):
                    await index_text_document(
                        file_path, 42, 1, "unused-in-unit-test", client
                    )

        self.assertEqual(client.embed.await_count, 2)
        save.assert_not_called()
