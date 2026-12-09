"""개발용 검색 실행: python -m app.search "식대 얼마야?" """

import argparse
import asyncio
import json

from app.database import get_database_url
from app.services.document_searcher import search_documents
from app.services.embedding import EmbeddingClient


async def main() -> None:
    parser = argparse.ArgumentParser(description="AI DB에서 문서 조각을 검색합니다.")
    parser.add_argument("question")
    parser.add_argument("--top-k", type=int, default=5)
    args = parser.parse_args()
    results = await search_documents(
        question=args.question,
        database_url=get_database_url(),
        embedding_client=EmbeddingClient.from_environment(),
        top_k=args.top_k,
    )
    print(json.dumps(results, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    asyncio.run(main())
