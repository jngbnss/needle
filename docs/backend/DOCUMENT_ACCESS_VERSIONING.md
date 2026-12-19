# 전체 6단계: 문서 권한·최신 버전·삭제

브랜치: `feat/document-access-versioning`, PR #11이 병합된 최신 main에서 분기.

## 6개 작업

1. `DocumentVisibility`, V6: 전사/부서 공개 범위·대상 부서·수정/삭제 시각 저장.
2. `DocumentPolicy`, `DocumentService`, `DocumentIndexStateService`: 조회·등록·수정·삭제·재시도에 동일한 접근 규칙 적용.
3. 문서 수정: 행 잠금과 expectedVersion 비교 후 버전 증가, 구 인덱스 시도 번호 제거, 검색 준비를 PENDING부터 다시 시작.
4. 문서 삭제: 원본 행을 남기는 논리 삭제. 목록·상세·재시도·AI 후보에서 제외하고 진행 중 인덱스 완료도 차단.
5. `ChatService`: 현재 로그인 회원이 읽을 수 있는 COMPLETED 문서·버전만 AI로 전송.
   응답 직전에 회원 상태와 접근 가능한 문서 목록을 다시 읽어, 생성 도중 변경됐으면 답변 전체를 버리고 409 반환.
   Python은 모델 프롬프트 작성 전과 출처 반환 전에 허용 문서·버전을 재검사한다.
6. 화면의 공개 범위·새 버전 등록·삭제 확인과 Java/Python/프론트 테스트 추가.

## 권한 규칙

| 역할 | 조회 | 관리 |
|---|---|---|
| 직원 | 전사 공개 + 본인 부서 문서 | 불가 |
| 매니저 | 전사 공개 + 본인 부서 문서 | 본인 부서 전용 문서만 |
| 관리자 | 전체 활성 문서 | 전체 활성 문서 |

관리에는 수정·공개 범위 변경·삭제·검색 준비 재시도가 포함된다.
매니저는 전사 공개로 승격하거나 다른 부서를 지정할 수 없다.
관리자는 전사 공개 또는 실제 부서를 선택할 수 있다. 미배정 부서는 대상이 아니다.
기존 문서는 V6에서 전사 공개로 유지한다. 기존 전사 문서를 부서 전용으로 전환하려면 관리자가 범위를 변경한다.
조회 권한이 없거나 삭제된 문서는 상세에서 404를 반환해 존재 여부를 노출하지 않는다.
화면의 canManage는 편의 표시이며 서버가 매 요청에 다시 권한을 확인한다.

## API

- `POST /api/documents`: 기존 multipart file에 선택적으로 visibility/departmentId 전달.
  관리자 기본 COMPANY, 매니저 기본 DEPARTMENT(본인 부서).
- `GET /api/documents`, `GET /api/documents/{id}`: 현재 회원 기준으로 필터링, visibility/departmentId/canManage 포함.
- `PUT /api/documents/{id}?expectedVersion=N`: multipart file로 새 버전 등록 후 AI 검색 준비 시도.
- `PATCH /api/documents/{id}/access`: `{visibility, departmentId, expectedVersion}`으로 공개 범위 변경.
  접근 범위 변경도 버전을 증가시켜 이미 진행 중인 검색·인덱싱을 무효화한다.
- `DELETE /api/documents/{id}?expectedVersion=N`: 논리 삭제 후 204.
- 수정/삭제의 버전 충돌은 409. 수정/삭제/범위 변경/인덱싱 재시도는 매니저·관리자와 CSRF가 필요하다.

## 보장 범위와 한계

- DB 원본 행과 AI DB의 과거 벡터는 즉시 물리 삭제하지 않는다. 조회·AI 사용 경로에서 차단하는 삭제다.
- 과거 벡터가 남아도 최신 버전·권한을 가진 백엔드의 명시적 후보 목록 밖에서는 검색·모델 전달·출처 반환하지 않는다.
- 구버전 원본 열람/복원 화면은 없다. 새 본문이 원본 행을 교체하며 버전 번호는 증가한다.
- 답변 생성 중 권한·문서·후보 목록이 바뀌면 안전하게 전체 답변을 버린다. 관련 없는 후보가 추가돼도 재질문이 필요할 수 있다.
- 이미 사용자 브라우저에 전달한 내용까지 원격으로 회수하지는 않는다. 다음 조회·검색 요청부터 최신 규칙을 적용한다.
- 실제 DB/모델/브라우저 배포 시연과 CI 검증은 전체 7단계 및 PR 준비에서 확인해야 한다.

## 주요 파일

- Java: Document/DocumentVisibility/DocumentPolicy/DocumentService/DocumentRepository/DocumentController,
  DocumentIndexStateService/DocumentIndexService/DocumentResponse/DocumentAccessRequest, ChatService/ChatController, V6 SQL.
- Python: services/answer_generator.py, dev_chat.py (검색 SQL의 명시적 번호·버전 필터는 기존 구현 유지).
- 프론트: DocumentScopeFields/DocumentManagement/DocumentUpload/DocumentDetail/DocumentIndexStatus, api/documents.js.

## 로컬 확인 결과

- 백엔드 관련 테스트 125개 중 121개 통과, PostgreSQL 테스트 4개는 환경 미설정으로 건너뜀.
- Python 테스트 119개 중 107개 통과, DB 테스트 12개 건너뜀.
- 프론트 210개 통과, build 성공. lint 오류 없음(기존 AuthContext Fast Refresh 경고 1개).
- git diff --check 통과. 실제 DB 마이그레이션·모델·브라우저 통합 시연과 원격 CI는 아직 확인하지 않았다.
- PR 전 재리뷰에서 답변 생성 도중 가입 승인이 취소되는 회귀 테스트를 추가했다.
