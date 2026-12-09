# 프론트팀: 채팅 API 연결

2026-12-04. 화면은 프론트팀이 구현한다. [화면 요구사항](../FRONTEND_CHAT_REQUIREMENTS.md)과 [계약 v1](../CHAT_API_CONTRACT.md)이 기준이다.
AI의 샘플 API는 준비됐고 Spring의 `/api/chat`는 백엔드팀 구현 대상이다.
이 PR은 React 화면·CSS·Vite 설정을 변경하지 않는다.

## 1. 프론트가 보낼 요청

기존 같은 출처의 `POST /api/chat`에 질문만 보낸다.
기존 `frontend/src/api/client.js`의 기본 BASE_URL은 `/api`이므로 함수 인수는 `/chat`이다. `VITE_API_BASE_URL`을 별도로 설정했다면 해당 주소를 확인한다.
전체 `/api/chat`를 인수로 넘겨 `/api/api/chat`가 되지 않게 한다.

```javascript
const result = await request('/chat', {
  method: 'POST',
  body: { question },
  signal: controller.signal,
})
```

사용자 ID·allowedScopes·모델·DB 주소·topK·requestId를 요청 본문에 추가하지 않는다.
`X-AI-Service-Token`은 Spring 서버만 사용한다. 브라우저 코드나 `VITE_*` 환경변수에 넣지 않는다.
세션은 기존 로그인 흐름을 유지한다. AI 서버에 브라우저가 직접 내부 인증을 하는 구조가 아니다.

## 2. 백엔드 구현 전 개발

우선 계약에 맞춘 가짜 응답으로 화면을 만들 수 있다. 실제 샘플 답변이 필요하면 로컬 Vite 개발 서버에서만
**정확한 `/api/chat` 경로 하나**를 `http://127.0.0.1:8000/api/v1/chat/dev`로 중계한다.
현재 `frontend/vite.config.js`의 일반 `/api` Spring 중계보다 이 경로가 먼저 적용되게 구성한다.
`/api/chat/extra`, `/api/auth/*`, `/api/documents`를 AI로 보내면 안 된다.
중계 대기는 웹 900초보다 일찍 끊기지 않게 하고, 개발 API는 loopback으로만 실행한다.

이 임시 설정은 **아직 구현되지 않았다**. [AI 샘플 실행 안내](../DEV_CHAT_DEMO.md)를 보고 프론트팀이 추가한다.
Spring `/api/chat`가 준비되면 임시 예외만 제거하고 기존 `/api` 중계를 사용한다.
개발 API는 질문 하나만 받으므로 내부 API용 추가 필드를 보내지 않는다.

## 3. 응답을 표시하는 방법

```json
{
  "requestId": "example-request-001",
  "answer": "근무일 하루 식대는 12,345원입니다.",
  "sources": [{
    "documentId": 900001, "documentVersion": 1, "chunkOrder": 0,
    "chunkText": "식대는 근무일 하루 12,345원입니다.",
    "sourceLocation": "meal_policy.txt:chars[0:40]"
  }]
}
```

답변과 출처 본문은 텍스트로 렌더링한다. HTML을 실행하지 않는다.
출처 키는 `(documentId, documentVersion, chunkOrder)` 조합이다.
출처는 검색 참고 후보이며 답변의 모든 문장을 증명한 목록이 아니다. 원문 링크·문서명을 추측하지 않는다.
`sources: []`나 근거 없음 답변은 정상 완료다. SSE 토큰 수신이나 대화 이력 전송은 아직 없다.

## 4. 오류·로딩·취소

```json
{"requestId":"example-request-001","error":{"code":"BUSY","message":"다른 응답을 만들고 있습니다."}}
```

현재 공통 `request` 함수는 오류 JSON 전체를 `Error.message` 문자열에 넣는다.
채팅 호출부에서 JSON을 안전하게 읽어 `error.code`, `error.message`, `requestId`를 표시하도록 구현한다.
파싱 불가능한 중계 오류·네트워크 장애도 별도로 처리한다. 기존 로그인·문서 호출 동작은 유지한다.

| 상태 | 화면 동작 |
| --- | --- |
| 전송 중 | 중복 제출 막기, 취소 제공, 초기 준비 안내 |
| 400 | 질문 입력 안내 |
| 외부 401 | 기존 세션 만료 흐름 |
| 403 | 권한 없음 안내 |
| 429 BUSY | 잠시 후 수동 재시도, 자동 반복 전송 안 함 |
| 503 NOT_READY/MODEL_UNAVAILABLE/SEARCH_UNAVAILABLE | 준비 또는 서비스 장애 안내, 요청 ID 표시 |
| 504 TIMEOUT | 시간 초과 안내와 수동 재시도 |
| 네트워크/502/500 | 안전한 오류 안내와 요청 ID가 있으면 표시 |

웹 한도는 기본 900초다. 모델 준비 최대 600초와 질문 처리 최대 240초를 포함한다.
AbortController로 취소·페이지 이탈을 처리하고 사용자 취소와 시간 초과를 구분한다.
이전 요청의 늦은 응답이 새 답변을 덮어쓰지 않게 한다. GPU 연산이 즉시 멈춘다는 안내는 하지 않는다.

## 5. 프론트 구현 완료 기준

1. 식대·휴가 질문 → 답변·참고 문서·요청 ID 표시.
2. Unicode 공백, 빈 값, 이모지 포함 2000/2001 코드 포인트 경계값 검증.
3. 출처 없음, 401·403·429·502·503·504, 깨진 응답, 취소 후 재전송을 테스트.
4. Enter/클릭 중복 전송 방지, 접근 가능한 라벨·로딩·오류 표시, 모바일 넘침 확인.
5. 로그인·문서 API의 기존 Spring 중계 유지, 서비스 토큰 노출 없음.

AI를 써서 구현할 때는 이 문서 → 화면 요구사항 → 계약 v1 → 기존 client.js 순서로 읽도록 지시한다.
가짜 응답 개발과 실제 샘플 API 연동 검증 결과를 구분해서 보고한다.
