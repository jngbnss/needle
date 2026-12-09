# 채팅 API 계약 v1

확정일: 2026-12-03. 사용자 결정에 따른 팀 구현 기준이다.
**계약 확정이며 모든 HTTP API가 구현 완료되었다는 뜻은 아니다.** 개발용 `/api/v1/chat/dev`와 샘플 DB를 구현했다. `/api/v1/chat`도 서비스 인증·검증·요청 ID 전달까지 구현했으나 현재는 샘플 DB와 PUBLIC만 허용한다. Spring·실문서 권한 검색은 미구현이다. 프론트·백엔드는 [프론트 연결 안내](frontend/AI_CHAT_INTEGRATION.md)와 [백엔드 연결 안내](backend/AI_CHAT_INTEGRATION.md)를 따른다.
v1은 단일 질문에 완성된 답변을 한 번에 반환한다. SSE는 후속 버전이다.

## 1. 연결 구조

| 구간 | 메서드·경로 | 용도 |
| --- | --- | --- |
| 웹 → Spring | `POST /api/chat` | 세션 로그인이 필요한 정식 웹 API |
| Spring → AI | `POST /api/v1/chat` | 서비스 인증·권한 필터가 필요한 내부 API |
| 로컬 웹 → AI | `POST /api/v1/chat/dev` | 백엔드 구현 전 가상 공개 문서 시연용 |

최종 구조는 `웹 → Spring → FastAPI → Docker Ollama`다.
프론트팀은 로컬 개발 시 **정확한 `/api/chat` 경로**만 개발용 AI API로 중계할 수 있으며, 로그인·문서 API는 기존 Spring 중계를 유지해야 한다.
Spring 구현 후 채팅 중계 대상만 전환한다. 임시 프론트와 Vite 예외 설정은 삭제/복원했으며 이 연결은 요구사항 단계다.

## 2. 공통 규칙

- 요청·응답은 JSON/UTF-8이다. 요청 Content-Type은 `application/json`이며 `charset=utf-8`을 허용한다.
- v1은 압축 요청을 받지 않는다. Content-Encoding은 없거나 identity여야 하며 그 외에는 415다.
- JSON 루트는 객체다. 키는 대소문자를 구분하고, 알 수 없는 필드와 중복 JSON 키는 400이다.
- 타입 자동 변환을 하지 않는다. 숫자·boolean·배열·null을 문자열로 바꾸지 않는다.
- `question`은 필수 문자열이다. 앞뒤 Unicode White_Space 제거 후 Unicode 코드 포인트 기준 1~2,000자다. Java도 UTF-16 길이 대신 code point로 센다.
- 한글·이모지·내부 줄바꿈은 허용한다. NUL, 잘못된 UTF-8, 고립 surrogate는 400이다.
- 본문 최대 크기는 외부·개발 API 16 KiB, 내부 API 32 KiB다. 초과는 파싱 전에 413이다.
- 요청 ID는 ASCII `[A-Za-z0-9._:-]` 1~64자다. 외부는 Spring, 개발용은 FastAPI가 UUID로 생성한다.
- 내부는 유효한 requestId를 그대로 반환한다. 누락·잘못된 ID로 400을 반환할 때는 새 UUID를 만든다.
- 성공·오류 모두 JSON `requestId`와 동일한 `X-Request-ID` 응답 헤더를 제공한다. 외부의 임의 요청 ID 헤더는 신뢰하지 않는다.

## 3. 웹 → Spring 요청

`POST /api/chat`. 기존 세션 쿠키로 사용자를 확인한다.

```json
{"question": "식대는 얼마인가요?"}
```

웹은 질문만 보낸다. allowedScopes, 사용자 ID, 모델 이름, DB 주소, topK, 대화 이력을 추가하면 400이다.
Spring이 세션에서 허용 범위를 계산하고 요청 ID를 생성한다. 기존 세션·CSRF 정책은 유지한다.
프론트는 같은 출처의 Vite 중계를 사용하고, 전송 중 중복 제출을 막는다.

## 4. Spring → AI 요청

`POST /api/v1/chat`. 내부 네트워크에서만 제공한다.
`X-AI-Service-Token` 헤더를 서버 환경변수 `AI_SERVICE_TOKEN`과 비교한다.
없거나 틀린 토큰은 401이다. 서버 토큰이 미설정이면 정식 내부 경로를 활성화하지 않는다.

현재 연결 개발 단계의 `/api/v1/chat`는 `ENABLE_INTERNAL_CHAT=true`와 `ENABLE_DEV_CHAT=true`일 때만 활성화한다.
토큰은 공백 없는 ASCII 32~256자이며 미설정·잘못된 설정은 시작을 거절한다. `needle_demo_` 전용 DB만 사용한다.
`["PUBLIC"]`만 검색하고, 유효한 부서·팀 범위나 혼합 범위는 검색하지 않고 503 NOT_READY를 반환한다.
이는 실문서 권한 필터의 구현을 뜻하지 않는다. 활성화된 API의 기계 판독 계약은 `/openapi.json`에서 제공한다.

```json
{
  "question": "식대는 얼마인가요?",
  "allowedScopes": ["PUBLIC"],
  "conversationHistory": [],
  "requestId": "req-example-001"
}
```

- 네 필드 모두 필수다. 기존 [AI 핸드오프](AI_HANDOFF.md)의 이름을 유지한다.
- 위 예시는 현재 샘플 API에서 실행할 수 있다. 아래 DEPT/TEAM 문법은 향후 실문서 계약이며 현재 올바른 형식이어도 503 NOT_READY다.
- allowedScopes는 최대 64개 문자열이다. 각 값은 1~128자이며 `PUBLIC`, `DEPT:<코드>`, `TEAM:<코드>`만 허용한다.
- 코드는 대소문자를 구분하는 ASCII `[A-Za-z0-9_-]+`다. 공백·빈 코드·별표·다른 접두사는 400이다.
- 원본 목록이 64개를 초과하면 중복 제거 전에 400이다. 허용된 목록의 중복은 제거한다.
- 빈 목록은 403이다. PUBLIC도 자동 추가하지 않는다. 문서 scope 중 하나라도 일치하면 대상이 되는 OR 조건이다.
- 부서·팀의 상하위 관계를 AI가 임의로 추론하지 않는다.
- conversationHistory는 v1에서 반드시 `[]`다. 누락·null·비어 있지 않은 목록은 400이다.
- 권한 범위는 있지만 그 안에 문서가 없는 것은 403이 아니라 정상적인 근거 없음 응답(200)이다.

### 정식 검색 준비 조건

Top K 선택 **이전**에 scope, 사용 가능 상태, 현재 활성 버전, 임베딩 모델 호환성을 필터링한다.
Top K는 서버 설정으로 관리하며 v1 기본 5다. 클라이언트는 변경하지 않는다.
문서 권한·상태·버전은 백엔드 정본에서 별도 AI DB로 동기화한다. DB 간 JOIN·외래키를 가정하지 않는다.
메타데이터가 누락됐거나 동기화 상태를 신뢰할 수 없는 문서는 제외한다.
삭제·권한 변경·버전 동기화가 준비되기 전에는 정식 경로를 준비 완료로 간주하지 않는다.

**현재 청크 테이블과 검색 함수에는 이 필터가 없다.** 메타데이터 동기화 계약·저장 구조·필터는 후속 구현이다.
필드를 받기만 하고 필터 없이 실문서 API를 열지 않는다. 현재 내부 API 역시 가상 공개 문서 전용이다.

## 5. 성공 응답

모든 채팅 경로는 같은 응답 형태를 사용한다. ID·버전·순서는 JSON 정수다.
동일 `(documentId, documentVersion, chunkOrder)` 중복을 제거하고 검색 순서를 유지한다. sources는 최대 5개다.

```json
{
  "requestId": "req-example-001",
  "answer": "식대는 근무일 하루 12,345원입니다.",
  "sources": [
    {
      "documentId": 7,
      "documentVersion": 1,
      "chunkOrder": 0,
      "chunkText": "식대는 근무일 하루 12,345원 지급합니다.",
      "sourceLocation": "benefits.txt:chars[0:32]"
    }
  ]
}
```

- 정상은 200이다. answer는 비어 있지 않은 문자열, sources는 항상 배열이다.
- 내부 함수의 snake_case는 응답 모델에서 위 camelCase로 바꾼다.
- sources는 모델에 준 **참고 후보**다. 실제 답변의 모든 주장을 검증한 인용 목록은 아니다.
- 문서명·원문 URL은 v1에 없다. 백엔드의 문서 열기 계약 확정 후 추가한다.
- distance, 모델명, 서버 파일 절대 경로, DB 정보는 외부 응답에서 제외한다.
- 검색 결과가 없으면 모델을 호출하지 않고 200을 반환한다. answer는 `찾은 문서에서 답변할 근거를 확인할 수 없습니다.`, sources는 `[]`다.
- 검색됐지만 실제 답이 없다고 모델이 응답해도 200이다. 이때 참고 후보가 sources에 남을 수 있다.
- 모델의 빈 출력·잘못된 응답 형식은 502다. 근거 없음이나 성공으로 바꾸지 않는다.
- 답이 없는 질문의 거절 성능과 문서 내 명령문에 대한 저항성은 별도 평가한다. 프롬프트만으로 보장하지 않는다.
- 답변·본문은 웹에서 텍스트로 렌더링한다. HTML을 실행하지 않는다.

## 6. 오류·시간 제한·취소

```json
{
  "requestId": "req-example-001",
  "error": {"code": "MODEL_UNAVAILABLE", "message": "답변 모델에 연결할 수 없습니다."}
}
```

오류에는 answer·sources를 넣지 않는다. 응답과 일반 로그에 토큰, 비밀번호, SQL, 원본 예외, 질문·문서 원문을 남기지 않는다.

| HTTP | code | 조건 |
| --- | --- | --- |
| 400 | INVALID_REQUEST | JSON·중복 키·필드·타입·문자열·scope 검증 실패 |
| 401 | UNAUTHENTICATED | 외부 세션 없음/만료 또는 내부 서비스 인증 실패 |
| 403 | FORBIDDEN | 허용 범위가 비어 있음 |
| 413 | PAYLOAD_TOO_LARGE | 요청 본문 바이트 제한 초과 |
| 415 | UNSUPPORTED_MEDIA_TYPE | JSON이 아닌 Content-Type 또는 누락 |
| 404 | NOT_FOUND | 없는 경로 또는 비활성 개발 API |
| 405 | METHOD_NOT_ALLOWED | 정의하지 않은 HTTP 메서드 |
| 429 | BUSY | 동시 처리 슬롯 초과. Retry-After: 5 포함 |
| 502 | INVALID_MODEL_RESPONSE | 빈 답변·깨진 모델 응답·임베딩 차원/값 불일치 |
| 503 | SEARCH_UNAVAILABLE | 검색 DB·임베딩 서비스 장애 |
| 503 | MODEL_UNAVAILABLE | 답변 모델 접속 실패·미설치·GPU 메모리 부족 |
| 503 | NOT_READY | 두 모델 동시 상주 실패, 필수 설정 또는 정식 검색 필터·메타데이터 준비 미완료 |
| 504 | TIMEOUT | 전체 처리 제한 시간 초과 |
| 500 | INTERNAL_ERROR | 분류되지 않은 내부 오류 |

Spring은 AI 내부 인증 401을 사용자 세션 만료로 전달하지 않는다. 서버 간 설정 장애로 취급해 외부에는 503 MODEL_UNAVAILABLE를 반환한다. 외부 세션이 없거나 만료된 경우만 프론트에 401 UNAUTHENTICATED를 반환한다.

- 인증을 DB·모델 작업 전에 수행한다. 본문 크기·입력 검증 후 작업 슬롯을 확보한다.
- FastAPI 기본 422는 계약이 아니다. 검증 예외를 위 400 형식으로 변환한다.
- 모델이 준비된 뒤 질문 처리 한도는 AI 240초다. 모델 준비가 필요하면 별도 최대 600초를 허용해 AI 최대 합계는 840초다. Spring 중계 구현 시 AI 대기 850초, 웹은 900초로 맞춘다. 단순 read timeout만으로 대체하지 않는다.
- 서버 시작 때 백그라운드로 모델을 준비하며, 유휴 해제 후 첫 질문도 같은 준비 작업을 기다린다. 개발 API에 구현했으며 Spring 중계는 후속 작업이다.
- 이 수치는 로컬 시연 실패 한도이며 목표 응답 시간이나 CPU에서의 성공 보장이 아니다.
- AI v1 기본은 프로세스 1개·동시 질문 1개·앱 대기열 없음이다. 초과 요청은 즉시 429다. 공유 제한 구현 전 여러 worker를 쓰지 않는다.
- DB는 검색 후 연결을 반환한다. 모델 대기 중 DB 연결을 유지하지 않는다. 오류·취소 시 작업 슬롯도 반환한다.
- 브라우저 연결 종료를 Spring·AI로 전달하고 결과 저장·재전송을 중단한다. Ollama/GPU 작업의 즉각 중단은 보장하지 않는다.
- 서버 자동 재시도·멱등 응답 캐시는 없다. 같은 질문을 다시 보내면 새 ID로 실행한다. 재시도는 사용자 동작으로 한다.
- 비스트리밍 응답은 처리가 끝난 뒤 한 번에 보낸다. 200 본문 뒤에 오류 JSON을 덧붙이지 않는다.

## 7. 개발용 API

`POST /api/v1/chat/dev`는 웹 계약처럼 질문만 받는다.
FastAPI가 ID를 생성하고 generate_answer를 호출한 뒤 응답 모델로 변환한다.

- `ENABLE_DEV_CHAT=true`일 때만 경로를 등록한다. 기본 false이며 비활성 상태는 404다.
- [데모 실행 안내](DEV_CHAT_DEMO.md)의 Compose override로 샘플 DB와 개발 API를 함께 준비한다. 연결 문자열은 libpq DSN 또는 URI를 허용한다.
- 별도 `DEV_CHAT_DATABASE_URL`이 필수이며 DB 이름은 `needle_demo_`로 시작해야 한다. 누락·조건 불일치 시 서버 시작을 거절한다.
- 가상 공개 문서만 저장한다. 백엔드의 인증·권한을 우회하는 운영 경로로 쓰지 않는다.
- 개발 API는 loopback에만 노출한다. Vite 중계로 같은 출처를 유지하고 CORS 전체 허용을 하지 않는다.
- 입력·오류·시간·동시성·응답 규칙은 정식 계약과 같다. 브라우저가 scope를 지정할 수 없다.
- Spring 연결 후 개발 경로를 끄고 채팅 중계 대상을 Spring으로 전환한다.

## 8. 다음 구현 및 SSE

기존 `POST /api/v1/chat/stream` 및 `token`, `sources`, `complete`, `error` 이벤트 이름은 유지한다.
SSE 상세 payload, 대화 저장, 원문 열기는 이번 v1에서 구현/확정했다고 보지 않는다.
구현 순서는 개발 API·테스트 → 가상 문서 인덱싱 → 웹 화면 → 권한·버전 동기화/필터 → 정식 AI API·Spring → SSE다.
[엣지케이스 확인 목록](CHAT_API_EDGE_CASES.md)을 구현 테스트 기준으로 사용한다.
