from dataclasses import dataclass
from pathlib import Path

import psycopg

from app.services.document_chunker import (
    CHUNK_OVERLAP,
    CHUNK_SIZE,
    chunk_document,
)

from app.services.document_reader import read_text_document
from app.services.embedding import EmbeddingClient


@dataclass(frozen=True)
class IndexedChunk:
    document_id: int
    document_version: int
    chunk_order: int
    chunk_text: str
    embedding: list[float]
    source_location: str
    model_name: str




async def save_document_chunks(
    database_url: str,
    chunks: list[IndexedChunk],
) -> int:

    if not chunks:
        raise ValueError("저장할 청크가 없습니다.")

    rows = []

    for chunk in chunks:

        if len(chunk.embedding) != 1024:


            raise ValueError("임베딩은 1024차원이어야 합니다.")

        vector_text = "[" + ",".join(
            str(value) for value in chunk.embedding
        ) + "]"

        rows.append(
            (
                chunk.document_id,
                chunk.document_version,
                chunk.chunk_order,
                chunk.chunk_text,
                vector_text,
                chunk.source_location,
                chunk.model_name,
            )
        )

    query = """
        INSERT INTO ai.document_chunks (
            document_id,
            document_version,
            chunk_order,
            chunk_text,
            embedding,
            source_location,
            model_name
        )
        VALUES (%s, %s, %s, %s, %s::vector, %s, %s)
    """

    async with await psycopg.AsyncConnection.connect(
        database_url,
        autocommit=True,
    ) as connection:

        async with connection.transaction():

            async with connection.cursor() as cursor:

                await cursor.executemany(query, rows)

    return len(rows)


async def index_text_document(
    file_path: Path,
    document_id: int,
    version: int,
    database_url: str,
    embedding_client: EmbeddingClient,
) -> int:


    if document_id < 1 or version < 1:


        raise ValueError("문서 ID와 버전은 1 이상이어야 합니다.")

    text = read_text_document(file_path)


    indexed_chunks = []


    for chunk in chunk_document(text):


        embedding = await embedding_client.embed(chunk.chunk_text)


        start = chunk.chunk_order * (CHUNK_SIZE - CHUNK_OVERLAP)


        end = start + len(chunk.chunk_text)


        indexed_chunks.append(
            IndexedChunk(
                document_id=document_id,
                document_version=version,
                chunk_order=chunk.chunk_order,
                chunk_text=chunk.chunk_text,
                embedding=embedding,
                source_location=(
                    f"{file_path.name}:chars[{start}:{end}]"
                ),
                model_name=embedding_client.model,
            )
        )


    return await save_document_chunks(
        database_url,
        indexed_chunks,
    )


# 기존 파일 경로 방식은 유지하고, 업로드 본문은 중복 방지 저장 경로를 사용한다.
async def index_document_content(
    text: str, filename: str, document_id: int, version: int,
    database_url: str, embedding_client: EmbeddingClient, runtime=None,
) -> int:
    from app.services.uploaded_indexer import index_uploaded_document
    if document_id < 1 or version < 1:
        raise ValueError("문서 ID와 버전은 1 이상이어야 합니다.")
    return await index_uploaded_document(text, filename, document_id, version,
                                         database_url, embedding_client, runtime)
