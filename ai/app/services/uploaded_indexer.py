import hashlib
import json

import psycopg

from app.services.document_chunker import CHUNK_SIZE, CHUNK_OVERLAP, chunk_document


class IndexBusy(Exception):
    pass


class DocumentPurged(Exception):
    pass


class IndexContentConflict(Exception):
    pass


async def index_uploaded_document(text, filename, document_id, version, database_url,
                                  embedding_client, runtime=None):
    # 내용의 동일성만 기록하고 본문을 로그에 남기지 않는다.
    fingerprint = hashlib.sha256(json.dumps(
        [filename, text, embedding_client.model], ensure_ascii=False,
        separators=(",", ":"),
    ).encode("utf-8")).hexdigest()
    async with await psycopg.AsyncConnection.connect(database_url, autocommit=True) as db:
        async with db.transaction():
            cursor = await db.execute("SELECT pg_try_advisory_xact_lock(%s)", (document_id,))
            if not (await cursor.fetchone())[0]:
                raise IndexBusy()
            cursor = await db.execute("SELECT 1 FROM ai.document_tombstones WHERE document_id = %s", (document_id,))
            if await cursor.fetchone():
                raise DocumentPurged()
            cursor = await db.execute(
                "SELECT content_hash, chunk_count FROM ai.document_index_jobs "
                "WHERE document_id = %s AND document_version = %s", (document_id, version))
            completed = await cursor.fetchone()
            if completed:
                if completed[0] != fingerprint:
                    raise IndexContentConflict()
                return completed[1]
            if runtime is not None:
                await runtime.ensure_ready()
            rows = []
            for chunk in chunk_document(text):
                if chunk.chunk_text.isspace():
                    continue
                vector = await embedding_client.embed(chunk.chunk_text)
                if len(vector) != 1024:
                    raise ValueError("임베딩은 1024차원이어야 합니다.")
                start = chunk.chunk_order * (CHUNK_SIZE - CHUNK_OVERLAP)
                location = f"{filename}:chars[{start}:{start + len(chunk.chunk_text)}]"
                rows.append((document_id, version, chunk.chunk_order, chunk.chunk_text,
                             "[" + ",".join(str(value) for value in vector) + "]",
                             location, embedding_client.model))
            if not rows:
                raise ValueError("저장할 문서 조각이 없습니다.")
            # 조각과 완료 기록은 같은 트랜잭션에서 확정한다. 실패하면 기존 데이터가 유지된다.
            await db.execute("DELETE FROM ai.document_chunks WHERE document_id = %s AND document_version = %s",
                             (document_id, version))
            async with db.cursor() as cursor:
                await cursor.executemany(
                    "INSERT INTO ai.document_chunks (document_id, document_version, chunk_order, "
                    "chunk_text, embedding, source_location, model_name) "
                    "VALUES (%s, %s, %s, %s, %s::vector, %s, %s)", rows)
            await db.execute(
                "INSERT INTO ai.document_index_jobs (document_id, document_version, content_hash, chunk_count) "
                "VALUES (%s, %s, %s, %s)", (document_id, version, fingerprint, len(rows)))
            return len(rows)


async def purge_uploaded_document(document_id, database_url):
    async with await psycopg.AsyncConnection.connect(database_url, autocommit=True) as db:
        async with db.transaction():
            cursor = await db.execute("SELECT pg_try_advisory_xact_lock(%s)", (document_id,))
            if not (await cursor.fetchone())[0]:
                raise IndexBusy()
            await db.execute("INSERT INTO ai.document_tombstones(document_id) VALUES (%s) ON CONFLICT DO NOTHING", (document_id,))
            await db.execute("DELETE FROM ai.document_chunks WHERE document_id=%s", (document_id,))
            await db.execute("DELETE FROM ai.document_index_jobs WHERE document_id=%s", (document_id,))
