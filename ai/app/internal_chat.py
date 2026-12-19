import asyncio
import hmac
import os
import re
from uuid import uuid4

from fastapi import Request
from fastapi.responses import Response
from pydantic import BaseModel
from starlette.requests import ClientDisconnect

from app.dev_chat import ChatError, error_response, read_json, validate_question, DevChatService


PATH = "/api/v1/chat"
REQUEST_ID = re.compile(r"[A-Za-z0-9._:-]{1,64}", re.ASCII)
SCOPE = re.compile(r"(?:PUBLIC|(?:DEPT|TEAM):[A-Za-z0-9_-]+)", re.ASCII)


class Source(BaseModel):
    documentId: int
    documentVersion: int
    chunkOrder: int
    chunkText: str
    sourceLocation: str


class ChatReply(BaseModel):
    requestId: str
    answer: str
    sources: list[Source]


class ErrorDetail(BaseModel):
    code: str
    message: str


class ChatFailure(BaseModel):
    requestId: str
    error: ErrorDetail


REQUEST_SCHEMA = {
    "type": "object", "additionalProperties": False,
    "required": ["question", "allowedScopes", "conversationHistory", "requestId"],
    "properties": {
        "question": {"type": "string", "minLength": 1,
                     "description": "앞뒤 Unicode 공백을 제거한 뒤 1~2000 코드 포인트여야 합니다."},
        "allowedScopes": {"type": "array", "minItems": 1, "maxItems": 64,
                          "items": {"type": "string", "maxLength": 128, "pattern": f"^{SCOPE.pattern}$"}},
        "conversationHistory": {"type": "array", "maxItems": 0},
        "requestId": {"type": "string", "pattern": "^[A-Za-z0-9._:-]{1,64}$"},
    },
}

UPLOADED_REQUEST_SCHEMA = {
    "type": "object", "additionalProperties": False,
    "required": REQUEST_SCHEMA["required"] + ["allowedDocuments"],
    "properties": {
        **REQUEST_SCHEMA["properties"],
        "allowedScopes": {"type": "array", "minItems": 1, "maxItems": 1,
                          "items": {"const": "UPLOADED"}},
        "allowedDocuments": {"type": "array", "maxItems": 256, "items": {
            "type": "object", "additionalProperties": False,
            "required": ["documentId", "documentVersion"],
            "properties": {"documentId": {"type": "integer", "minimum": 1},
                           "documentVersion": {"type": "integer", "minimum": 1}},
        }},
    },
}


def validate_payload(data):
    if type(data) is not dict or set(data) != set(REQUEST_SCHEMA["required"]):
        raise ChatError(400, "INVALID_REQUEST", "내부 API의 필수 필드 네 개만 보내 주세요.")
    if type(data['requestId']) is not str or not REQUEST_ID.fullmatch(data['requestId']):
        raise ChatError(400, "INVALID_REQUEST", "요청 ID 형식이 올바르지 않습니다.")
    question = validate_question(data['question'])
    history = data['conversationHistory']
    if type(history) is not list or history:
        raise ChatError(400, "INVALID_REQUEST", "v1의 conversationHistory는 빈 배열이어야 합니다.")
    scopes = data['allowedScopes']
    if type(scopes) is not list or len(scopes) > 64 or any(
        type(scope) is not str or not 1 <= len(scope) <= 128 or not SCOPE.fullmatch(scope)
        for scope in scopes
    ):
        raise ChatError(400, "INVALID_REQUEST", "허용 범위 형식이 올바르지 않습니다.")
    if not scopes:
        raise ChatError(403, "FORBIDDEN", "허용된 문서 범위가 없습니다.")
    # 이 단계에서는 가상 공개 문서만 제공한다. 권한을 무시하고 검색하지 않는다.
    if set(scopes) != {'PUBLIC'}:
        raise ChatError(503, "NOT_READY", "부서·팀 문서 검색은 아직 준비되지 않았습니다.")
    return question


def install_internal_chat(app):
    flag = os.getenv('ENABLE_INTERNAL_CHAT', 'false').lower()
    if flag not in ('true', 'false'):
        raise ValueError('ENABLE_INTERNAL_CHAT는 true 또는 false여야 합니다.')
    app.state.chat_paths.add(PATH)
    if flag == 'false':
        return
    token = os.getenv('AI_SERVICE_TOKEN', '')
    if not 32 <= len(token) <= 256 or any(not 33 <= ord(c) <= 126 for c in token):
        raise ValueError('AI_SERVICE_TOKEN은 공백 없이 ASCII 32~256자로 설정하세요.')
    service = getattr(app.state, 'dev_chat', None)
    uploaded_service = None
    uploaded_flag = os.getenv('ENABLE_UPLOADED_CHAT', 'false').lower()
    if uploaded_flag not in ('true', 'false'):
        raise ValueError('ENABLE_UPLOADED_CHAT는 true 또는 false여야 합니다.')
    if uploaded_flag == 'true':
        from app.internal_index import index_database_url
        uploaded_service = DevChatService(index_database_url(), getattr(app.state, 'model_runtime', None))
        app.state.uploaded_chat = uploaded_service
    if service is None and uploaded_service is None:
        raise ValueError('현재 내부 API는 ENABLE_DEV_CHAT와 가상 문서 전용 DB가 필요합니다.')

    @app.post(PATH, response_model=ChatReply, tags=['sample-chat'],
              summary='백엔드 전용 문서 채팅 API',
              description='PUBLIC은 샘플 DB, UPLOADED는 업로드 전용 DB의 명시된 문서·버전만 검색합니다. 부서별 ACL은 후속 범위입니다.',
              responses={code: {'model': ChatFailure} for code in (400, 401, 403, 413, 415, 429, 500, 502, 503, 504)},
              openapi_extra={'requestBody': {'required': True, 'content': {'application/json': {
                  'schema': {'oneOf': [REQUEST_SCHEMA, UPLOADED_REQUEST_SCHEMA]}}}},
                             'security': [{'AIServiceToken': []}]})
    async def chat(request: Request):
        request_id = str(uuid4())
        started = asyncio.get_running_loop().time()
        try:
            supplied = request.headers.get('X-AI-Service-Token', '')
            if not hmac.compare_digest(supplied.encode('utf-8'), token.encode('ascii')):
                raise ChatError(401, 'UNAUTHENTICATED', '내부 서비스 인증에 실패했습니다.')
            read_deadline = service.deadline if service is not None else uploaded_service.deadline
            async with asyncio.timeout(read_deadline):
                data = await read_json(request, max_body=32 * 1024)
                if type(data) is dict and type(data.get('requestId')) is str and REQUEST_ID.fullmatch(data['requestId']):
                    request_id = data['requestId']
                if type(data) is dict and data.get('allowedScopes') == ['UPLOADED']:
                    if uploaded_service is None:
                        raise ChatError(503, 'NOT_READY', '업로드 문서 검색이 준비되지 않았습니다.')
                    question, references = validate_uploaded_payload(data)
                else:
                    if service is None:
                        raise ChatError(503, 'NOT_READY', '샘플 문서 검색이 준비되지 않았습니다.')
                    question = validate_payload(data)
                    references = None
            if references is not None:
                return await uploaded_service.respond(request, question=question, request_id=request_id,
                                                      started=started, allowed_documents=references)
            return await service.respond(request, question=question, request_id=request_id, started=started)
        except ChatError as error:
            return error_response(error, request_id)
        except TimeoutError:
            return error_response(ChatError(504, 'TIMEOUT', '요청 처리 시간이 초과됐습니다.'), request_id)
        except ClientDisconnect:
            return Response(status_code=499, headers={'X-Request-ID': request_id})

    # Swagger의 Authorize 버튼으로 서버 간 인증 헤더를 시험할 수 있다.
    original_openapi = app.openapi

    def openapi():
        schema = original_openapi()
        schema.setdefault('components', {}).setdefault('securitySchemes', {})['AIServiceToken'] = {
            'type': 'apiKey', 'in': 'header', 'name': 'X-AI-Service-Token',
        }
        return schema

    app.openapi = openapi


def validate_uploaded_payload(data):
    required = set(REQUEST_SCHEMA['required']) | {'allowedDocuments'}
    if set(data) != required or type(data['requestId']) is not str or not REQUEST_ID.fullmatch(data['requestId']):
        raise ChatError(400, 'INVALID_REQUEST', '업로드 문서 검색 요청 형식을 확인해주세요.')
    question = validate_question(data['question'])
    if type(data['conversationHistory']) is not list or data['conversationHistory']:
        raise ChatError(400, 'INVALID_REQUEST', '이전 대화는 아직 지원하지 않습니다.')
    references = data['allowedDocuments']
    if type(references) is not list or len(references) > 256:
        raise ChatError(400, 'INVALID_REQUEST', '검색 대상 문서 목록을 확인해주세요.')
    seen = set()
    for reference in references:
        if type(reference) is not dict or set(reference) != {'documentId', 'documentVersion'}:
            raise ChatError(400, 'INVALID_REQUEST', '검색 대상 문서 형식을 확인해주세요.')
        key = (reference['documentId'], reference['documentVersion'])
        if (type(key[0]) is not int or not 1 <= key[0] <= 9223372036854775807
                or type(key[1]) is not int or not 1 <= key[1] <= 2147483647 or key in seen):
            raise ChatError(400, 'INVALID_REQUEST', '문서 번호와 버전을 확인해주세요.')
        seen.add(key)
    return question, references
