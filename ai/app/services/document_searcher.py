import psycopg
import json
import os
import math
from psycopg.rows import dict_row

from app.services.embedding import EmbeddingClient


# 숫자로 바꾼 질문과 비슷한 문서 조각을 최대 top_k개 가져온다.
def relevance_limit():
    value = float(os.getenv("AI_MAX_COSINE_DISTANCE", "0.5"))
    if not math.isfinite(value) or not 0 <= value <= 2:
        raise ValueError("AI_MAX_COSINE_DISTANCE must be between 0 and 2")
    return value


async def search_similar_chunks(
    database_url: str,  # 연결할 DB 주소
    question_embedding: list[float],  # 질문을 임베딩한 숫자 목록
    top_k: int = 5,  # 가져올 최대 개수. 따로 지정하지 않으면 5개
) -> list[dict]:
    # 검색 결과를 최소 1개는 요청해야 한다.
    if top_k < 1:
        raise ValueError("top_k는 1 이상이어야 합니다.")

    # 저장된 문서 벡터와 비교하려면 질문도 숫자 1024개로 이루어져야 한다.
    if len(question_embedding) != 1024:
        raise ValueError("질문 임베딩은 1024차원이어야 합니다.")

    # 숫자 목록을 DB가 벡터로 읽을 수 있는 문자열로 바꾼다.
    # 예: [0.1, 0.2] → "[0.1,0.2]"
    vector_text = "[" + ",".join(
        str(value) for value in question_embedding
    ) + "]"

    # 문서 번호, 본문, 원문 위치 등을 함께 가져온다.
    # <=>는 질문과 문서의 거리 계산이다. 거리가 작을수록 비슷하다.
    # ORDER BY: 가까운 순서로 정렬한다. 거리가 같으면 id 순서로 정렬한다.
    # LIMIT: 요청한 개수까지만 가져온다.
    query = """
        SELECT
            document_id,
            document_version,
            chunk_order,
            chunk_text,
            source_location,
            embedding <=> %s::vector AS distance
        FROM ai.document_chunks
        WHERE embedding <=> %s::vector <= %s
        ORDER BY distance ASC, id ASC
        LIMIT %s
    """

    # DB에 연결한다. async with를 벗어나면 오류가 나도 연결을 닫는다.
    async with await psycopg.AsyncConnection.connect(
        database_url,
        autocommit=True,  # 이 조회는 별도의 commit 호출 없이 실행한다.
        row_factory=dict_row,  # 결과를 {"chunk_text": "본문", ...} 형태로 받는다.
    ) as connection:
        # cursor는 DB에 SQL을 보내고 결과를 받는 통로다.
        async with connection.cursor() as cursor:
            # SQL의 %s 자리에 질문 벡터와 개수를 안전하게 전달한다.
            await cursor.execute(query, (vector_text, vector_text, relevance_limit(), top_k))
            # 찾은 문서 조각들을 목록으로 반환한다. 결과가 없으면 []다.
            return await cursor.fetchall()


# 질문을 임베딩한 뒤 문서 검색을 실행한다.
async def search_documents(
    question: str,
    database_url: str,
    embedding_client: EmbeddingClient,
    top_k: int = 5,
) -> list[dict]:
    if not question.strip():
        raise ValueError("질문이 비어 있습니다.")

    if top_k < 1:
        raise ValueError("top_k는 1 이상이어야 합니다.")

    question_embedding = await embedding_client.embed(question)

    return await search_similar_chunks(
        database_url=database_url,
        question_embedding=question_embedding,
        top_k=top_k,
    )


async def search_uploaded_documents(question, database_url, embedding_client, allowed_documents, top_k=5):
    if not allowed_documents:
        return []
    if not 1 <= top_k <= 5 or len(allowed_documents) > 256:
        raise ValueError("검색 범위를 확인해주세요.")
    vector = await embedding_client.embed(question)
    if len(vector) != 1024:
        raise ValueError("질문 임베딩은 1024차원이어야 합니다.")
    vector_text = "[" + ",".join(str(value) for value in vector) + "]"
    query = """
        SELECT c.document_id, c.document_version, c.chunk_order,
               c.chunk_text, c.source_location, c.embedding <=> %s::vector AS distance
        FROM ai.document_chunks c
        JOIN ai.document_index_jobs j
          ON j.document_id = c.document_id AND j.document_version = c.document_version
        JOIN jsonb_to_recordset(%s::jsonb) AS a("documentId" bigint, "documentVersion" integer)
          ON a."documentId" = c.document_id AND a."documentVersion" = c.document_version
        WHERE c.embedding <=> %s::vector <= %s
        ORDER BY distance ASC, c.id ASC LIMIT %s
    """
    async with await psycopg.AsyncConnection.connect(database_url, autocommit=True, row_factory=dict_row) as db:
        cursor = await db.execute(query, (vector_text, json.dumps(allowed_documents), vector_text, relevance_limit(), top_k))
        return await cursor.fetchall()
