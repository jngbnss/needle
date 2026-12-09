# 백엔드팀: AI 채팅 연결

2026-12-04. 이 문서와 [계약 v1](../CHAT_API_CONTRACT.md)을 읽고 Spring 부분을 구현한다.
AI의 `POST /api/v1/chat`는 구현했다. 현재는 **가상 문서 전용 DB와 PUBLIC 범위만 허용하는 연결 개발 단계**다.
실제 사내 문서 권한·최신 버전 검색이 완료된 정식 서비스가 아니다.
Spring의 `POST /api/chat`, 로그인 연결, 중계·저장은 백엔드팀이 구현한다.

## 1. AI 서버 실행

[실행 안내](../DEV_CHAT_DEMO.md)를 따라 샘플 DB를 만든다. 기존 `.env`에 아래 항목을 설정한다.

```dotenv
ENABLE_INTERNAL_CHAT=true
AI_SERVICE_TOKEN=
```

`AI_SERVICE_TOKEN`에는 무작위 ASCII 32~256자를 채운다. 빈 값·공백·한글은 시작 시 거부된다.
비밀 값은 로컬 `.env`나 서버 비밀 저장소에만 둔다. 커밋·문서·브라우저 환경변수에 넣지 않는다.
AI와 Spring에 같은 값을 설정한다. AI 서버의 실제 Compose 환경 전달은 `compose.demo.yaml`에 구현했다.
기본값은 `ENABLE_INTERNAL_CHAT=false`이므로 활성화 전에는 404다.

```powershell
docker compose -f compose.yaml -f compose.gpu.yaml -f compose.demo.yaml up --build -d
Invoke-RestMethod http://127.0.0.1:8000/health/models
```

CPU는 GPU override만 생략한다. `ready` 전에도 채팅 요청은 가능하며, 모델 준비를 기다린다.
다운로드·준비·응답은 별개다. 초기 준비는 기본 최대 600초, 준비 후 질문 처리는 최대 240초다.

## 2. Spring에서 호출할 API

- 호스트에서 Spring 실행: `http://127.0.0.1:8000/api/v1/chat`.
- 같은 Compose 네트워크에서 Spring 실행: `http://ai-server:8000/api/v1/chat`.
- `Content-Type: application/json; charset=utf-8`.
- `X-AI-Service-Token: <서버 비밀 값>`.
- OpenAPI: `http://127.0.0.1:8000/openapi.json`, Swagger: `/docs`. 내부 경로는 활성화했을 때만 스키마에 나타난다.

```json
{
  "question": "근무일 하루 식대는 얼마인가요?",
  "allowedScopes": ["PUBLIC"],
  "conversationHistory": [],
  "requestId": "spring-request-001"
}
```

네 필드는 모두 필수다. 타입 변환·추가 필드·중복 JSON 키는 허용하지 않는다.
질문은 Unicode 공백 제거 후 코드 포인트 1~2000자다. 내부 본문은 최대 32 KiB다.
`requestId`는 Spring이 생성한 UUID를 권장하며 ASCII `[A-Za-z0-9._:-]` 1~64자다.
성공과 오류 모두 같은 ID가 JSON과 `X-Request-ID`에 반환된다. 인증 실패·파싱 실패·잘못된 ID에는 AI가 새 UUID를 만든다.
유효한 JSON에 유효한 ID가 있으면 다른 필드 오류 때도 그 ID를 유지한다.

현재 allowedScopes 동작:

| 값 | 결과 |
| --- | --- |
| `["PUBLIC"]` | 가상 식대·휴가 문서 검색 |
| 중복 PUBLIC, 원본 최대 64개 | 중복을 같은 범위로 취급 |
| `[]` | 403 FORBIDDEN |
| 올바른 DEPT/TEAM 또는 PUBLIC과의 혼합 | 503 NOT_READY, DB·모델 호출 안 함 |
| 잘못된 형식·원본 65개 이상 | 400 INVALID_REQUEST |

이 제한을 피해 모든 사용자에게 PUBLIC을 자동 부여하거나 사내 문서를 샘플 DB에 넣지 않는다.
백엔드는 **로컬 샘플 연결 모드에서만** PUBLIC을 보내고 실제 문서 연결은 후속 권한 구현 뒤에 한다.

## 3. Spring이 구현할 외부 API

`POST /api/chat`는 기존 세션에서 로그인 사용자를 확인하고 질문 하나만 받는다.
`SessionConst.LOGIN_EMPLOYEE_ID`, `AuthService.findById` 등 기존 인증 방식을 따른다.
브라우저가 보내는 scope·사용자 ID·서비스 토큰·요청 ID는 신뢰하거나 전달하지 않는다.
현재 샘플 모드에서는 Spring이 PUBLIC과 빈 이력을 넣고, 고유 요청 ID를 만들어 AI를 호출한다.
기존 쿠키·CSRF 정책을 유지한다. 이 문서는 Spring 구현을 포함하지 않는다.

```json
{"question": "근무일 하루 식대는 얼마인가요?"}
```

AI 성공 응답의 예시:

```json
{
  "requestId": "spring-request-001",
  "answer": "근무일 하루 식대는 12,345원입니다.",
  "sources": [{
    "documentId": 900001,
    "documentVersion": 1,
    "chunkOrder": 0,
    "chunkText": "근무일 하루 식대는 12,345원입니다.",
    "sourceLocation": "meal_policy.txt:chars[0:40]"
  }]
}
```

외부 성공 응답은 이 구조를 그대로 유지한다. 출처는 최대 5개이며 검증된 문장별 인용이 아니라 검색 참고 후보다.
원문 URL·문서명이 없으므로 추측해서 필드를 만들지 않는다. `sources: []`와 근거 없음 답변도 200이다.
단일 질문만 지원하고 대화 저장·SSE는 이번 연결 범위가 아니다.

## 4. 오류·시간·취소

실패는 `{"requestId":"...","error":{"code":"NOT_READY","message":"..."}}` 형태다.
상태·code 표는 [계약](../CHAT_API_CONTRACT.md)을 따른다.

- 외부 세션 없음/만료는 Spring의 401 UNAUTHENTICATED. AI 내부 인증의 401은 사용자 로그아웃 사유가 아니다. Spring은 서버 설정 장애로 기록하고 외부에는 503 MODEL_UNAVAILABLE로 변환한다.
- 정상 AI 오류는 상태·code·안전한 message·ID를 유지한다. 429는 `Retry-After: 5`도 전달한다.
- AI 연결 실패는 503 MODEL_UNAVAILABLE, Spring 대기 초과는 504 TIMEOUT으로 동일 오류 구조를 만든다.
- AI가 보낸 응답이 계약과 다르거나 요청 ID가 다르면 성공으로 전달하지 않고 502 INVALID_MODEL_RESPONSE로 처리한다.
- Spring의 전체 AI 대기 한도는 850초, 웹은 900초다. 단순 소켓 읽기 제한만으로 전체 한도를 대체하지 않는다.
- 자동 재시도하지 않는다. 요청당 고유 ID로 추적하고 질문·문서·토큰·원본 예외를 일반 로그에 남기지 않는다.
- 클라이언트 취소를 AI 요청 취소로 전달한다. GPU의 즉각적인 연산 중지는 보장하지 않는다.
- AI는 프로세스 1개·동시 질문 1개다. 개발 API와 내부 API가 슬롯을 공유하며 추가 질문은 429다.

## 5. 백엔드 구현 완료 기준

1. 세션 없는 요청은 AI 호출 전에 401, 브라우저의 권한 조작은 400.
2. 로그인 → 질문 → 샘플 식대/휴가 답변·출처가 같은 requestId로 반환됨.
3. 토큰 누락/오류, 400·403·429·502·503·504, 깨진 JSON·잘못된 ID·응답 필드, 취소를 테스트함.
4. 429의 Retry-After와 응답 X-Request-ID를 유지하고, 내부 토큰은 프론트에 노출되지 않음.
5. 실제 사내 문서를 읽는 모드는 권한·삭제·최신 버전 동기화 전까지 열리지 않음.

AI를 써서 구현할 때는 이 문서 → 계약 v1 → 기존 AuthController 순서로 읽고, 백엔드 코드만 변경하도록 지시한다.
계약을 바꿔야 하면 먼저 두 팀 문서와 AI 계약 테스트를 함께 변경한다.
