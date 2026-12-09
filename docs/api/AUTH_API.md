# 회원가입 API 설계

2026-12-09. **회원가입·가입 부서 목록 백엔드를 구현했다. 로그인·로그아웃·내 정보·가입 승인은 아직 구현하지 않았다.** 역할·승인 정책은 [요구사항](../AUTH_REQUIREMENTS.md), 테이블은 [ERD](../ERD.md)가 기준이다. 검증 범위와 남은 작업은 [리뷰 기록](../backend/SIGNUP_REVIEW.md)을 참고한다.
기존 프론트의 `/api/auth` 경로를 유지한다. 참고 프로젝트의 `/api/v1` 경로를 그대로 복사하지 않는다.

## POST /api/auth/signup

로그인 없이 가입을 신청한다. `Content-Type: application/json`.

### 요청

```json
{
  "name": "김니들",
  "email": "needle@example.com",
  "password": "example-password-only",
  "departmentId": 1
}
```

- 네 필드는 필수다. `departmentId`는 양의 JSON 정수다. 기존 회원 정리용 `미배정` 부서는 선택할 수 없다.
- 이름·이메일·비밀번호 길이와 정규화는 [요구사항](../AUTH_REQUIREMENTS.md#2-회원가입-요구사항)을 따른다.
- 이름·이메일 정규화는 DTO 생성 시 검증보다 먼저 실행한다. 비밀번호 원문은 바꾸지 않는다.
- `role`, `status`, 사용자 ID 등 정의되지 않은 필드는 받지 않고 `400 INVALID_REQUEST`로 거부한다.
- 중복 JSON 키·추가 JSON 본문·문자열과 숫자/boolean 사이의 자동 타입 변환은 거부한다. NUL·고립 surrogate·잘못된 UTF-8도 거부한다. 정상 한글·이모지는 허용한다.
- 비밀번호 확인값은 프론트에서만 사용한다. 서비스 토큰이나 AI 권한 범위를 받지 않는다.

### 성공: 201 Created

```json
{
  "id": 1,
  "name": "김니들",
  "email": "needle@example.com",
  "departmentId": 1,
  "role": "EMPLOYEE",
  "status": "PENDING"
}
```

회원 객체를 직접 반환한다. 비밀번호·해시는 포함하지 않는다. 세션을 생성하지 않는다.
프론트는 “가입 신청이 접수됐습니다. 관리자 승인 후 로그인할 수 있습니다.”를 안내한다.
현재 가입 화면의 즉시 로그인 안내는 이 승인 정책에 맞게 수정해야 한다.

### 실패

| HTTP | code | 예시 |
|---|---|---|
| 400 | INVALID_REQUEST | 필수값 누락, 형식·타입·길이 오류, 추가 필드, 깨진 JSON |
| 400 | INVALID_DEPARTMENT | 존재하지 않는 부서 또는 가입 선택 대상이 아닌 부서 |
| 409 | EMAIL_ALREADY_EXISTS | 정규화한 이메일이 이미 등록됨. 승인 대기도 중복에 포함 |
| 415 | UNSUPPORTED_MEDIA_TYPE | JSON이 아닌 요청 |
| 500 | INTERNAL_ERROR | 예상하지 못한 서버 오류 |

```json
{
  "requestId": "example-request-id",
  "error": {
    "code": "EMAIL_ALREADY_EXISTS",
    "message": "이미 가입된 이메일입니다."
  }
}
```

- 오류 형식은 기존 채팅의 `requestId + error` 구조를 사용한다. 채팅 계약 자체는 변경하지 않는다.
- 서버가 요청 ID를 생성하고 같은 값을 `X-Request-ID` 헤더에도 반환한다.
- 프론트는 `error.message`를 읽는다. 현재 공통 API 클라이언트는 실패 본문을 문자열로 읽으므로 JSON 오류를 해석하도록 후속 수정해야 한다.
- SQL, 제약조건명, 원본 예외, 비밀번호·해시를 응답·일반 로그에 노출하지 않는다.
- DB 제약 오류를 모두 이메일 중복이라고 처리하지 않는다. 이메일 고유 제약 위반만 `409 EMAIL_ALREADY_EXISTS`로 변환한다.
- 이번 회원가입은 세션 쿠키를 사용하지 않는다. 세션 로그인 도입 시 CSRF 교환 방법도 인증 계약에 추가한다.

## GET /api/auth/signup-departments

부서 선택을 위해 회원가입과 함께 구현할 공개 API다. 로그인 불필요.

성공 `200 OK`:

```json
[
  { "id": 1, "name": "개발팀" },
  { "id": 2, "name": "인사팀" }
]
```

- 부서명 오름차순, 이름이 같으면 ID 오름차순으로 반환한다. 부서가 없으면 `[]`.
- 부서 ID·이름만 공개한다. 기존 회원 정리용 `미배정` 부서는 목록에서 제외한다. 직원·관리자·문서 정보는 반환하지 않는다.
- 부서 생성 API는 최고관리자 인증 후 구현한다. 처음에는 테스트 준비 데이터 또는 로컬 개발 초기 데이터로 확인한다.

## 후속 API

`POST /api/auth/login`, `POST /api/auth/logout`, `GET /api/auth/me`는 프론트에 호출 코드만 있고 새 백엔드에는 아직 없다.
회원가입 다음에 세션·승인 상태·CSRF·응답을 문서화하고 구현한다. 승인·부서관리자 지정 API도 별도 설계 후 추가한다.
