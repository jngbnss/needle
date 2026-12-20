# 프론트 연결 요청: 역할 관리·문서 목록·백그라운드 검색 준비

작업 브랜치: `feat/backend-ai-mvp-improvements`.
프론트 코드는 이번 작업에서 변경하지 않았습니다. 아래 계약에 맞춘 프론트 작업과 함께 반영해야 합니다.

## 1. 직원 → 매니저 지정 화면

- ADMIN에게 회원 관리 메뉴를 추가해주세요.
- `GET /api/admin/users?page=0&size=20&q=검색어`: 이름·이메일 검색, 페이지는 0부터, size 1~100, q 최대 100자.
- 응답은 `{items,page,size,totalElements,totalPages}`입니다.
- items 필드: `id,name,email,role,status,departmentId`. 비밀번호 정보는 반환하지 않습니다.
- ACTIVE 회원의 역할 선택은 EMPLOYEE / MANAGER 두 개입니다.
- `PATCH /api/admin/users/{id}/role`, JSON: `{"role":"MANAGER"}` 또는 `{"role":"EMPLOYEE"}`. 성공 200 + 변경된 회원 정보.
- ADMIN 계정은 선택 불가로 표시해주세요. 이 API는 관리자 생성·강등을 지원하지 않습니다.
- PENDING 회원은 먼저 기존 가입 승인 화면에서 실제 부서를 지정·승인해야 합니다. MANAGER는 실제 부서가 필요합니다.
- 저장 중 중복 클릭 방지, 성공 후 해당 행 갱신, 409에는 상태를 새로고침하도록 안내해주세요.
- 권한 변경 대상의 기존 세션은 다음 업무 API 요청에서 최신 DB 역할로 재검사됩니다. 화면 메뉴는 `/api/auth/me` 재조회 결과로 갱신하고, 403이면 권한 변경 가능성을 안내해주세요.

## 2. 문서 목록 검색·페이지 나누기 (기존 배열 응답 변경)

`GET /api/documents?page=0&size=20&q=휴가`

```json
{
  "items": [{
    "id": 12,
    "filename": "휴가규정.docx",
    "preview": "연차 신청 방법...",
    "documentVersion": 2,
    "indexStatus": "PENDING",
    "indexErrorCode": null,
    "visibility": "DEPARTMENT",
    "departmentId": 10,
    "canManage": true
  }],
  "page": 0,
  "size": 20,
  "totalElements": 31,
  "totalPages": 2
}
```

- 기존 `response.map(...)`을 `response.items.map(...)`으로 변경해주세요.
- 목록에서 `content` 대신 `preview`를 사용합니다. 전체 본문은 기존 `GET /api/documents/{id}`에서만 받습니다.
- 검색 대상은 파일명입니다. `%`, `_`는 검색 연산자로 해석하지 않고 문자 그대로 찾습니다.
- 검색어 변경 시 page=0으로 초기화하고, 이전 요청의 늦은 응답이 최신 검색 결과를 덮지 않게 취소/요청 번호 처리를 해주세요.
- 정렬은 등록 시각 내림차순, 같은 시각이면 id 내림차순입니다.
- 권한 없는 문서·삭제 문서는 목록과 전체 개수에서 제외됩니다.

## 3. 업로드 완료와 AI 검색 준비 완료를 나눠 표시

- 업로드 `POST /api/documents`는 파일 저장 후 201을 반환합니다. AI 처리가 끝날 때까지 기다리지 않습니다.
- 파일 교체 PUT, 공개 범위 변경 PATCH도 저장 후 반환합니다. 보통 `indexStatus=PENDING`입니다.
- 상태: PENDING=대기 / PROCESSING=처리 중 / COMPLETED=질문 가능 / FAILED=실패.
- 문서 상세 GET을 3~5초 간격으로 조회해 상태를 갱신해주세요. 화면을 떠나거나 완료되면 polling을 정리해주세요.
- 네트워크 오류 시 간격을 늘리고 수동 새로고침을 제공해주세요. 파일 업로드·교체 POST/PUT을 자동 재전송하지 마세요.
- FAILED 문서의 재시도 버튼: `POST /api/documents/{id}/index`, 성공 202 + 문서 응답. 매니저/관리자 + 관리 가능한 문서만 허용합니다.
- COMPLETED 문서 재시도는 새 작업을 만들지 않고 현재 문서를 반환합니다.
- 서버 내부에서 일시 실패를 재시도하므로 PENDING 중에는 재시도 버튼 대신 대기 안내를 보여주세요.

## 4. TXT + DOCX 업로드

- 파일 선택 accept: `.txt,.docx`.
- 업로드 파일 자체는 최대 1MiB(1,048,576 bytes)입니다. 빈 파일을 막아주세요.
- TXT는 기존처럼 UTF-8입니다. DOCX는 서버에서 글자 본문을 추출합니다.
- 암호화·매크로 문서, 추출 본문 1MiB 초과, 압축 해제 8MiB 초과 등은 400으로 거절됩니다.
- DOCX의 서식·그림·표 배치·머리말/꼬리말·주석은 AI 검색 대상이 아닙니다. 표 안의 본문 글자는 추출됩니다.
- 상세 본문은 텍스트로 출력하고, 문서 내용을 HTML로 실행하지 마세요.
- 출처의 chars 위치는 추출 텍스트 기준입니다. Word 페이지 번호로 표시하지 마세요.

## 5. 과거 버전 다운로드·복원

- `GET /api/documents/{id}/versions?page=0&size=20` → `[{documentVersion,filename}]`, 최신 버전부터 반환.
- 권한 필터가 적용되므로 한 페이지가 size보다 작거나 비어 있어도 전체 이력이 없다고 단정하지 마세요. 필요하면 다음 페이지 조회 버튼을 유지해주세요.
- `GET /api/documents/{id}/versions/{version}/original` → 파일 다운로드. Blob으로 받아 Content-Disposition의 이름을 사용해주세요.
- `POST /api/documents/{id}/versions/{version}/restore?expectedVersion=현재버전` → 202 + 새 문서 응답.
- 복원은 과거 파일과 본문으로 새 버전을 만듭니다. 현재 공개 범위를 유지하고 AI 검색을 다시 준비합니다.
- 관리 권한이 있는 사용자에게 복원 버튼을 제공하고 확인창을 띄워주세요. 409이면 최신 문서를 다시 조회해주세요.
- 현재 문서와 과거 버전 모두 읽을 권한이 있어야 다운로드·복원할 수 있습니다. 권한 없는 이력은 404입니다.
- 이번 기능은 살아 있는 문서의 이전 버전 복원입니다. 삭제한 문서의 휴지통 복구 기능은 포함하지 않습니다.
- 이번 브랜치 이전의 덮어쓴 버전은 복구할 수 없습니다. 기존 TXT의 현재 버전만 이력으로 가져옵니다.

## 6. 관리자 영구 삭제

- 일반 삭제는 기존 `DELETE /api/documents/{id}?expectedVersion=현재버전`입니다.
- 일반 삭제 후 삭제 버전은 +1입니다. 예: 버전 3 삭제 → 영구 삭제 요청 expectedVersion=4.
- ADMIN만 `POST /api/admin/documents/{id}/purge?expectedVersion=삭제버전`을 호출할 수 있습니다. 성공 202.
- 삭제되지 않은 문서에는 409(DELETE_FIRST), 버전이 달라도 409입니다.
- “원본과 이력 및 AI 검색 데이터가 영구 제거됩니다” 확인을 받고 실행해주세요.
- `GET /api/admin/documents/{id}/purge-status` → `{"status":"PENDING|RUNNING|DONE|FAILED","errorCode":null}`.
- DONE에서 완료 안내, FAILED에서 수동 재시도(동일 purge POST) 안내. 202 자체를 삭제 완료로 표시하지 마세요.
- 이번 API에는 휴지통 목록이 없습니다. 삭제 직후 알고 있는 문서 id·삭제 버전으로 영구 삭제하거나, 별도 휴지통 목록은 후속 논의가 필요합니다.

## 7. AI 질문 화면

- 질문 API와 답변·출처 모양은 유지됩니다.
- 관련성이 낮으면 답변 근거가 없다는 안내와 빈 sources가 반환됩니다. 오류 화면으로 바꾸지 마세요.
- 256개는 내부 한 묶음 크기입니다. 화면에서 전체 문서 개수를 256개로 제한하지 마세요.
- 409 DOCUMENT_CONTEXT_CHANGED는 답변 생성 도중 문서/권한이 바뀐 경우입니다. 이전 답변은 표시하지 않고 재질문 안내를 보여주세요.
- 많은 문서 검색은 시간이 걸릴 수 있습니다. 기존 요청 취소·늦은 응답 차단을 유지해주세요.

모든 변경 요청은 기존 공통 API client의 세션 쿠키·CSRF 처리를 사용합니다. AI 서비스 토큰은 프론트로 전달하지 않습니다.

## 프론트 완료 기준

1. 관리자 직원→매니저→직원 변경, 직원의 직접 API 접근 차단 안내.
2. 문서 검색·다음 페이지·검색 중 이전 요청 취소, 목록에서 전체 본문을 기대하지 않음.
3. DOCX 등록 → PENDING/PROCESSING → COMPLETED 표시, 실패·재시도 표시.
4. 원본 다운로드와 버전 충돌 처리, 다른 부서 이력은 노출하지 않음.
5. 영구 삭제 202와 DONE 구분, 실패 안내.
6. 기존 인증/권한/문서 흐름 테스트를 새 API 계약으로 갱신.
