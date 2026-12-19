import asyncio
import json
import os
from uuid import uuid4

import httpx
import psycopg
from fastapi import Request
from fastapi.responses import JSONResponse, Response
from psycopg.conninfo import conninfo_to_dict, make_conninfo
from starlette.exceptions import HTTPException as StarletteHTTPException

from app.services.answer_generator import generate_answer
from app.services.embedding import EmbeddingClient
from app.services.ollama import OllamaClient
from app.model_runtime import ModelPreparationError, ModelPreparationTimeout


PATH = "/api/v1/chat/dev"
MAX_BODY = 16 * 1024
WHITESPACE = "\u0009\u000a\u000b\u000c\u000d\u0020\u0085\u00a0\u1680\u2000\u2001\u2002\u2003\u2004\u2005\u2006\u2007\u2008\u2009\u200a\u2028\u2029\u202f\u205f\u3000"


class ChatError(Exception):
    def __init__(self, status, code, message):
        self.status, self.code, self.message = status, code, message


def error_response(error, request_id):
    headers = {"X-Request-ID": request_id}
    if error.status == 429:
        headers["Retry-After"] = "5"
    if error.status == 405:
        headers["Allow"] = "POST"
    return JSONResponse(
        {"requestId": request_id, "error": {"code": error.code, "message": error.message}},
        status_code=error.status, headers=headers,
    )


def demo_database_url():
    value = os.getenv("DEV_CHAT_DATABASE_URL", "")
    try:
        valid = value and conninfo_to_dict(value).get("dbname", "").startswith("needle_demo_")
    except psycopg.ProgrammingError:
        valid = False
    if not valid:
        raise ValueError("DEV_CHAT_DATABASE_URL에는 needle_demo_ 전용 DB가 필요합니다.")
    return make_conninfo(value, connect_timeout=5, options="-c statement_timeout=10000")


def unique_object(pairs):
    result = {}
    for key, value in pairs:
        if key in result:
            raise ValueError("Duplicate JSON key")
        result[key] = value
    return result


def reject_constant(value):
    raise ValueError("Non-standard JSON number")


async def read_json(request, max_body=MAX_BODY):
    media = request.headers.get("content-type", "").lower().split(";")
    if media[0].strip() != "application/json" or request.headers.get("content-encoding", "identity").lower() != "identity":
        raise ChatError(415, "UNSUPPORTED_MEDIA_TYPE", "JSON 형식으로 요청해 주세요.")
    for parameter in media[1:]:
        key, _, value = parameter.partition("=")
        if key.strip() == "charset" and value.strip().strip('"') != "utf-8":
            raise ChatError(415, "UNSUPPORTED_MEDIA_TYPE", "UTF-8 형식을 사용해 주세요.")
    body = bytearray()
    async for piece in request.stream():
        if len(body) + len(piece) > max_body:
            raise ChatError(413, "PAYLOAD_TOO_LARGE", "요청 크기가 너무 큽니다.")
        body.extend(piece)
    try:
        return json.loads(body.decode("utf-8"), object_pairs_hook=unique_object,
                          parse_constant=reject_constant)
    except (ValueError, UnicodeError, RecursionError):
        raise ChatError(400, "INVALID_REQUEST", "유효한 UTF-8 JSON 객체로 요청해 주세요.") from None


def validate_question(value):
    if type(value) is not str:
        raise ChatError(400, "INVALID_REQUEST", "질문은 문자열이어야 합니다.")
    question = value.strip(WHITESPACE)
    if not 1 <= len(question) <= 2000 or any(c == "\0" or 0xD800 <= ord(c) <= 0xDFFF for c in question):
        raise ChatError(400, "INVALID_REQUEST", "질문은 공백을 제외해 1~2,000자로 입력해 주세요.") from None
    return question


async def read_question(request):
    data = await read_json(request)
    if type(data) is not dict or set(data) != {"question"}:
        raise ChatError(400, "INVALID_REQUEST", "question 필드만 보내 주세요.")
    return validate_question(data["question"])


async def model_call(operation, unavailable_code):
    try:
        return await operation
    except httpx.TimeoutException:
        raise ChatError(504, "TIMEOUT", "모델 응답 시간이 초과됐습니다.") from None
    except httpx.HTTPError:
        raise ChatError(503, unavailable_code, "모델에 연결할 수 없습니다.") from None
    except (ValueError, RuntimeError, TypeError, AttributeError):
        raise ChatError(502, "INVALID_MODEL_RESPONSE", "모델 응답을 읽을 수 없습니다.") from None


class SearchClient(EmbeddingClient):
    async def embed(self, text):
        vector = await model_call(super().embed(text), "SEARCH_UNAVAILABLE")
        if len(vector) != 1024 or not any(vector):
            raise ChatError(502, "INVALID_MODEL_RESPONSE", "검색 벡터 형식이 올바르지 않습니다.")
        return vector


class AnswerClient(OllamaClient):
    async def generate(self, question):
        return await model_call(super().generate(question), "MODEL_UNAVAILABLE")


def public_result(result, request_id, allowed_documents=None):
    if type(result) is not dict or type(result.get("answer")) is not str or not result["answer"].strip():
        raise ValueError("Invalid answer")
    if type(result.get("sources")) is not list:
        raise ValueError("Invalid sources")
    sources, seen = [], set()
    for chunk in result["sources"]:
        key = (chunk["document_id"], chunk["document_version"], chunk["chunk_order"])
        if any(type(value) is not int for value in key) or key[0] < 1 or key[1] < 1 or key[2] < 0:
            raise ValueError("Invalid source identifiers")
        if allowed_documents is not None and not any(
                item["documentId"] == key[0] and item["documentVersion"] == key[1]
                for item in allowed_documents):
            raise ValueError("Source is outside the authorized document versions")
        if key in seen:
            continue
        text, location = chunk["chunk_text"], chunk["source_location"]
        if type(text) is not str or not text.strip() or type(location) is not str or not location:
            raise ValueError("Invalid source text")
        if location.startswith(("/", "\\")) or (len(location) > 2 and location[1:3] in (":\\", ":/")):
            raise ValueError("Absolute paths are not public sources")
        seen.add(key)
        sources.append(dict(documentId=key[0], documentVersion=key[1], chunkOrder=key[2],
                            chunkText=text, sourceLocation=location))
        if len(sources) == 5:
            break
    return {"requestId": request_id, "answer": result["answer"], "sources": sources}


async def wait_for_disconnect(request):
    while True:
        if (await request.receive())["type"] == "http.disconnect":
            return


class DevChatService:
    def __init__(self, database_url, runtime=None):
        self.database_url = database_url
        self.embedding_client = SearchClient.from_environment()
        self.ollama_client = AnswerClient.from_environment()
        self.active = False
        self.deadline = 240
        self.answer = generate_answer
        self.runtime = runtime

    async def prepare_and_answer(self, question, answer_budget, allowed_documents=None):
        if self.runtime:
            try:
                await self.runtime.ensure_ready()
            except ModelPreparationTimeout:
                raise ChatError(504, "TIMEOUT", "AI 모델 준비 시간이 초과됐습니다.") from None
            except ModelPreparationError:
                raise ChatError(503, "NOT_READY", "두 AI 모델을 준비하지 못했습니다. 모델 상태와 메모리를 확인해 주세요.") from None
        async with asyncio.timeout(answer_budget):
            if allowed_documents is None:
                return await self.answer(question, self.database_url, self.embedding_client, self.ollama_client)
            return await self.answer(question, self.database_url, self.embedding_client, self.ollama_client,
                                     allowed_documents=allowed_documents)

    async def respond(self, request, *, question=None, request_id=None, started=None, allowed_documents=None):
        request_id = request_id or str(uuid4())
        tasks = []
        acquired = False
        started = asyncio.get_running_loop().time() if started is None else started
        try:
            async with asyncio.timeout(self.deadline):
                if question is None:
                    question = await read_question(request)
            if self.active:
                raise ChatError(429, "BUSY", "다른 답변을 만들고 있습니다. 잠시 후 다시 시도해 주세요.")
            self.active, acquired = True, True
            remaining = self.deadline - (asyncio.get_running_loop().time() - started)
            preparation_budget = self.runtime.prepare_timeout if self.runtime else 0
            async with asyncio.timeout(remaining + preparation_budget):
                if allowed_documents is None:
                    work = asyncio.create_task(self.prepare_and_answer(question, remaining))
                else:
                    work = asyncio.create_task(self.prepare_and_answer(question, remaining, allowed_documents))
                disconnect = asyncio.create_task(wait_for_disconnect(request))
                tasks = [work, disconnect]
                done, _ = await asyncio.wait(tasks, return_when=asyncio.FIRST_COMPLETED)
                if disconnect in done:
                    return Response(status_code=499, headers={"X-Request-ID": request_id})
                body = public_result(work.result(), request_id, allowed_documents)
                return JSONResponse(body, headers={"X-Request-ID": request_id})
        except ChatError as error:
            return error_response(error, request_id)
        except (TimeoutError, httpx.TimeoutException):
            return error_response(ChatError(504, "TIMEOUT", "답변 처리 시간이 초과됐습니다."), request_id)
        except psycopg.Error as error:
            status = 504 if error.sqlstate == "57014" else 503
            code = "TIMEOUT" if status == 504 else "SEARCH_UNAVAILABLE"
            return error_response(ChatError(status, code, "문서 검색을 완료하지 못했습니다."), request_id)
        except (ValueError, TypeError, KeyError):
            return error_response(ChatError(502, "INVALID_MODEL_RESPONSE", "답변 결과 형식이 올바르지 않습니다."), request_id)
        except Exception:
            return error_response(ChatError(500, "INTERNAL_ERROR", "답변 중 오류가 발생했습니다."), request_id)
        finally:
            for task in tasks:
                task.cancel()
            if tasks:
                await asyncio.gather(*tasks, return_exceptions=True)
            if acquired:
                self.active = False


def install_dev_chat(app):
    app.state.chat_paths = {PATH}
    flag = os.getenv("ENABLE_DEV_CHAT", "false").lower()
    if flag not in ("true", "false"):
        raise ValueError("ENABLE_DEV_CHAT는 true 또는 false여야 합니다.")
    if flag == "true":
        service = DevChatService(demo_database_url(), getattr(app.state, "model_runtime", None))
        app.state.dev_chat = service

        @app.post(PATH)
        async def chat(request: Request):
            return await service.respond(request)

    from fastapi.exception_handlers import http_exception_handler

    @app.exception_handler(StarletteHTTPException)
    async def http_error(request, error):
        if request.url.path not in app.state.chat_paths:
            return await http_exception_handler(request, error)
        code = "METHOD_NOT_ALLOWED" if error.status_code == 405 else "NOT_FOUND"
        return error_response(ChatError(error.status_code, code, "요청한 채팅 경로를 사용할 수 없습니다."), str(uuid4()))
