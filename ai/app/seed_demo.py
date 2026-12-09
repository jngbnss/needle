import asyncio
from pathlib import Path

import psycopg from psycopg.conninfo import conninfo_to_dict

from app.database import get_database_url
from app.services.document_chunker import CHUNK_OVERLAP, CHUNK_SIZE, chunk_document
from app.services.document_reader import read_text_document
from app.services.embedding import EmbeddingClient


SAMPLES = ((900001, "meal_policy.txt"), (900002, "leave_policy.txt"))


async def seed_demo(database_url, embedding_client, directory=None):
    if not conninfo_to_dict(database_url).get("dbname", "").startswith("needle_demo_"):
        raise ValueError("샘플은 needle_demo_ DB에만 저장할 수 있습니다.")
    directory = directory or Path(__file__).resolve().parents[1] / "samples"
    async with await psycopg.AsyncConnection.connect(database_url, autocommit=True) as db:
        for document_id, filename in SAMPLES:
            chunks = list(chunk_document(read_text_document(directory / filename)))
            expected = [(c.chunk_order, c.chunk_text, embedding_client.model) for c in chunks]
            cursor = await db.execute(
                "SELECT chunk_order, chunk_text, model_name FROM ai.document_chunks "
                "WHERE document_id = %s AND document_version = 1 ORDER BY chunk_order", (document_id,),
            )
            if await cursor.fetchall() == expected:
                print(f"Sample ready: {filename}", flush=True)
                continue
            rows = []
            for chunk in chunks:
                vector = await embedding_client.embed(chunk.chunk_text)
                if len(vector) != 1024:
                    raise ValueError("샘플 임베딩은 1024차원이어야 합니다.")
                start = chunk.chunk_order * (CHUNK_SIZE - CHUNK_OVERLAP)
                location = f"{filename}:chars[{start}:{start + len(chunk.chunk_text)}]"
                rows.append((document_id, chunk.chunk_order, chunk.chunk_text,
                             "[" + ",".join(str(v) for v in vector) + "]", location, embedding_client.model))
            async with db.transaction():
                await db.execute("DELETE FROM ai.document_chunks WHERE document_id = %s", (document_id,))
                async with db.cursor() as cursor:
                    await cursor.executemany(
                        "INSERT INTO ai.document_chunks (document_id, document_version, chunk_order, "
                        "chunk_text, embedding, source_location, model_name) "
                        "VALUES (%s, 1, %s, %s, %s::vector, %s, %s)", rows,
                    )
            print(f"Sample indexed: {filename}", flush=True)


if __name__ == "__main__":
    asyncio.run(seed_demo(get_database_url(), EmbeddingClient.from_environment()))
