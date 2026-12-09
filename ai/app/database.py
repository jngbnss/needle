import os

import psycopg
from psycopg.conninfo import make_conninfo


def get_database_url() -> str:
    """Docker가 전달한 환경변수를 읽어 연결 정보를 만든다. 값을 로그에 출력하지 않는다."""
    required = ("PGHOST", "PGPORT", "PGDATABASE", "PGUSER", "PGPASSWORD")
    if any(not os.getenv(name) for name in required):
        raise ValueError("AI DB 연결 환경변수가 필요합니다.")

    # 문자열을 직접 이어 붙이지 않아 비밀번호의 특수문자도 안전하게 처리한다.
    return make_conninfo(
        host=os.environ["PGHOST"],
        port=os.environ["PGPORT"],
        dbname=os.environ["PGDATABASE"],
        user=os.environ["PGUSER"],
        password=os.environ["PGPASSWORD"],
        connect_timeout=5,
        options="-c statement_timeout=10000",
    )


async def check_database_connection() -> None:
    """실제 AI 계정으로 접속하고 검색 테이블을 읽을 수 있는지 확인한다."""
    async with await psycopg.AsyncConnection.connect(
        get_database_url(), autocommit=True
    ) as connection:
        await connection.execute("SELECT embedding FROM ai.document_chunks LIMIT 0")
