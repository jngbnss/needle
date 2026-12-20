import asyncio
import hmac
import os
from uuid import uuid4

import psycopg
from fastapi import Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel, ConfigDict, Field, ValidationError
from app.dev_chat import ChatError, error_response, read_json
from app.internal_index import index_database_url
from app.services.document_searcher import search_uploaded_documents, relevance_limit
from app.services.embedding import EmbeddingClient
from app.services.uploaded_indexer import purge_uploaded_document, IndexBusy

class Reference(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    documentId: int = Field(ge=1, le=9223372036854775807)
    documentVersion: int = Field(ge=1, le=2147483647)

class SearchRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    question: str = Field(min_length=1, max_length=2000)
    allowedDocuments: list[Reference] = Field(min_length=1, max_length=256)
    requestId: str = Field(min_length=1,max_length=64,pattern=r"^[A-Za-z0-9._:-]+$")

class PurgeRequest(BaseModel):
    model_config = ConfigDict(extra="forbid", strict=True)
    documentId: int = Field(ge=1,le=9223372036854775807)
    requestId: str = Field(min_length=1,max_length=64,pattern=r"^[A-Za-z0-9._:-]+$")

def install_document_tools(app):
    if os.getenv("ENABLE_DOCUMENT_INDEXING", "false").lower() != "true":
        return
    token=os.getenv("AI_SERVICE_TOKEN", "")
    if not 32 <= len(token) <= 256 or any(not 33 <= ord(c) <= 126 for c in token):
        raise ValueError("AI_SERVICE_TOKEN 설정을 확인해주세요.")
    database_url=index_database_url()
    relevance_limit()
    embedding=EmbeddingClient.from_environment()
    gate=asyncio.Lock()

    async def handle(request, model, purge=False):
        request_id=str(uuid4())
        try:
            supplied=request.headers.get("X-AI-Service-Token", "")
            if not hmac.compare_digest(supplied.encode("utf-8"),token.encode("ascii")):
                raise ChatError(401,"UNAUTHENTICATED","내부 서비스 인증에 실패했습니다.")
            async with asyncio.timeout(840):
                try:
                    payload=model.model_validate(await read_json(request,max_body=65536))
                except ValidationError:
                    raise ChatError(400,"INVALID_REQUEST","요청 형식을 확인해주세요.") from None
                request_id=payload.requestId
                if gate.locked():
                    raise ChatError(429,"BUSY","잠시 후 다시 시도해주세요.")
                async with gate:
                    if purge:
                        await purge_uploaded_document(payload.documentId,database_url)
                        result={"requestId":request_id,"documentId":payload.documentId}
                    else:
                        if not payload.question.strip() or "\0" in payload.question or any(0xD800 <= ord(c) <= 0xDFFF for c in payload.question):
                            raise ChatError(400,"INVALID_REQUEST","질문을 확인해주세요.")
                        runtime=getattr(app.state,"model_runtime",None)
                        if runtime is not None:
                            await runtime.ensure_ready()
                        chunks=await search_uploaded_documents(payload.question,database_url,embedding,
                                    [item.model_dump() for item in payload.allowedDocuments])
                        result={"requestId":request_id,"candidates":[{"documentId":c["document_id"],
                            "documentVersion":c["document_version"],"distance":c["distance"]} for c in chunks]}
                return JSONResponse(result,headers={"X-Request-ID":request_id})
        except ChatError as error:
            return error_response(error,request_id)
        except IndexBusy:
            return error_response(ChatError(429,"BUSY","같은 문서를 처리 중입니다."),request_id)
        except TimeoutError:
            return error_response(ChatError(504,"TIMEOUT","처리 시간이 초과되었습니다."),request_id)
        except Exception:
            return error_response(ChatError(503,"DOCUMENT_SERVICE_UNAVAILABLE","문서 서비스를 이용할 수 없습니다."),request_id)

    @app.post("/api/v1/documents/search")
    async def search(request: Request):
        return await handle(request,SearchRequest)

    @app.post("/api/v1/documents/purge")
    async def purge(request: Request):
        return await handle(request,PurgeRequest,True)
