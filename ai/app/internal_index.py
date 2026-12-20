import asyncio
import hmac
import os
from uuid import uuid4

import httpx
import psycopg
from fastapi import Request
from pydantic import BaseModel, ConfigDict, Field, ValidationError
from psycopg.conninfo import conninfo_to_dict, make_conninfo

from app.dev_chat import ChatError, error_response, read_json
from app.model_runtime import ModelPreparationError, ModelPreparationTimeout
from app.services.document_indexer import index_document_content
from app.services.embedding import EmbeddingClient
from app.services.uploaded_indexer import IndexBusy, IndexContentConflict, DocumentPurged


PATH = "/api/v1/documents/index"
MAX_FILE_BYTES = 1024 * 1024
MAX_REQUEST_BYTES = MAX_FILE_BYTES * 6 + 16384


class IndexDocumentRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)

    documentId: int = Field(ge=1, le=9223372036854775807)
    documentVersion: int = Field(ge=1, le=2147483647)
    filename: str = Field(min_length=5, max_length=255)
    content: str = Field(min_length=1, max_length=MAX_FILE_BYTES)
    requestId: str = Field(min_length=1, max_length=64, pattern=r"^[A-Za-z0-9._:-]+$")


def index_database_url():
    value = os.getenv("DOCUMENT_INDEX_DATABASE_URL", "")
    try:
        database = conninfo_to_dict(value).get("dbname", "")
    except psycopg.ProgrammingError:
        raise ValueError("문서 검색용 DB 설정을 확인해주세요.") from None
    if not database.startswith("needle_documents_"):
        raise ValueError("DOCUMENT_INDEX_DATABASE_URL에는 needle_documents_ 전용 DB가 필요합니다.")
    return make_conninfo(value, connect_timeout=5, options="-c statement_timeout=10000")


def validate_document(payload):
    filename = payload.filename
    if (not filename.strip() or not filename.lower().endswith((".txt", ".docx"))
            or "/" in filename or "\\" in filename or any(ord(c)<32 or 127<=ord(c)<160 for c in filename)
            or filename.lower() in (".txt", ".docx")):
        raise ChatError(400, "INVALID_DOCUMENT", "TXT 또는 DOCX 파일 이름을 확인해주세요.")
    try:
        filename.encode("utf-8")
        content_bytes = payload.content.encode("utf-8")
    except UnicodeError:
        raise ChatError(400, "INVALID_DOCUMENT", "문서에 사용할 수 없는 문자가 있습니다.") from None
    if len(content_bytes) > MAX_FILE_BYTES:
        raise ChatError(413, "DOCUMENT_TOO_LARGE", "문서는 1MB 이하여야 합니다.")
    if not payload.content.lstrip("\ufeff").strip() or "\0" in payload.content:
        raise ChatError(400, "INVALID_DOCUMENT", "문서 내용을 확인해주세요.")


def install_internal_index(app):
    flag = os.getenv("ENABLE_DOCUMENT_INDEXING", "false").lower()
    if flag not in ("true", "false"):
        raise ValueError("ENABLE_DOCUMENT_INDEXING은 true 또는 false여야 합니다.")
    if flag == "false":
        return

    token = os.getenv("AI_SERVICE_TOKEN", "")
    if not 32 <= len(token) <= 256 or any(not 33 <= ord(c) <= 126 for c in token):
        raise ValueError("AI_SERVICE_TOKEN은 공백 없이 ASCII 32~256자로 설정하세요.")
    database_url = index_database_url()
    embedding_client = EmbeddingClient.from_environment()
    gate = asyncio.Lock()

    @app.post(PATH)
    async def index_document(request: Request):
        request_id = str(uuid4())
        try:
            supplied = request.headers.get("X-AI-Service-Token", "")
            if not hmac.compare_digest(supplied.encode("utf-8"), token.encode("ascii")):
                raise ChatError(401, "UNAUTHENTICATED", "내부 서비스 인증에 실패했습니다.")

            async with asyncio.timeout(840):
                data = await read_json(request, max_body=MAX_REQUEST_BYTES)
                try:
                    payload = IndexDocumentRequest.model_validate(data)
                except ValidationError:
                    raise ChatError(400, "INVALID_REQUEST", "문서 요청 형식을 확인해주세요.") from None
                request_id = payload.requestId
                validate_document(payload)
                if gate.locked():
                    raise ChatError(429, "BUSY", "다른 문서를 처리 중입니다. 잠시 후 다시 시도해주세요.")
                async with gate:
                    runtime = getattr(app.state, "model_runtime", None)
                    count = await index_document_content(
                        text=payload.content,
                        filename=payload.filename,
                        document_id=payload.documentId,
                        version=payload.documentVersion,
                        database_url=database_url,
                        embedding_client=embedding_client,
                        runtime=runtime,
                    )
                from fastapi.responses import JSONResponse
                return JSONResponse({"requestId": request_id, "documentId": payload.documentId,
                                     "documentVersion": payload.documentVersion, "chunkCount": count},
                                    headers={"X-Request-ID": request_id})
        except ChatError as error:
            return error_response(error, request_id)
        except (TimeoutError, httpx.TimeoutException, ModelPreparationTimeout):
            return error_response(ChatError(504, "TIMEOUT", "문서 처리 시간이 초과되었습니다."), request_id)
        except IndexBusy:
            return error_response(ChatError(429, "BUSY", "같은 문서를 처리 중입니다."), request_id)
        except DocumentPurged:
            return error_response(ChatError(410, "DOCUMENT_PURGED", "영구 삭제된 문서입니다."), request_id)
        except IndexContentConflict:
            return error_response(ChatError(409, "INDEX_CONTENT_CONFLICT", "같은 버전의 문서 내용이 다릅니다."), request_id)
        except (psycopg.Error, ModelPreparationError):
            return error_response(ChatError(503, "INDEX_UNAVAILABLE", "문서 처리 서비스를 이용할 수 없습니다."), request_id)
        except Exception:
            return error_response(ChatError(502, "INDEX_FAILED", "문서 검색 준비에 실패했습니다."), request_id)
