# ERD

## 회원·부서 ERD — 새 백엔드 구현 목표

2026-12-15. [요구사항](AUTH_REQUIREMENTS.md), [인증 API](api/AUTH_API.md)에 맞춰 V2 회원·부서 매핑과 V3 역할 이름 변환을 구현했다. 서버 시작 시 미적용 마이그레이션을 순서대로 적용한다. 로그인은 구현했고, 내 정보·로그아웃·권한 관리 API는 후속 범위다.

```mermaid
erDiagram
    DEPARTMENTS o|--o{ USERS : belongs_to
    DEPARTMENTS {
        bigint id PK
        varchar name UK "100자, 필수"
        timestamptz created_at "필수"
    }
    USERS {
        bigint id PK
        bigint department_id FK "최고관리자만 NULL 허용"
        varchar name "100자, 필수"
        varchar email UK "254자, 소문자, 필수"
        varchar password_hash "255자, 필수"
        varchar role "ADMIN, MANAGER, EMPLOYEE"
        varchar status "PENDING, ACTIVE"
        timestamptz created_at "필수"
    }
```

- 실제 테이블명은 `backend.users`, `backend.departments`다. ID는 자동 생성한다.
- 한 회원은 최대 한 부서에 소속되고, 한 부서는 여러 회원을 가진다. 최고관리자를 위해 부서 관계 자체는 선택 사항이다.
- 일반 회원·부서관리자의 부서는 필수다. `role = ADMIN OR department_id IS NOT NULL` 조건을 DB 제약으로도 보장한다.
- 부서명은 앞뒤 공백 제거 후 1~100자이며 중복되지 않는다. 소속 회원이 있는 부서는 삭제하지 않는다.
- 역할은 별도 세 테이블이 아닌 `users.role`로 구분한다. `MANAGER`는 자신의 소속 부서를 관리하고 `ADMIN`은 최고관리자다. 실제 관리 API는 후속 구현한다.
- 별도 `departments.manager_id`는 처음에 만들지 않는다. 부서장 한 명 지정 기능이 필요해지면 추가한다.
- `password_hash`는 원문 비밀번호가 아니다. 역할·상태 기본값은 `EMPLOYEE / PENDING`이다.
- 최고관리자는 서버 측 별도 초기 생성 절차로 `ADMIN / ACTIVE`를 부여할 예정이다. 일반 가입 요청으로 만들지 않는다.

### V1에서 V2로 변경하는 내용

현재 `V1__create_users.sql`에는 부서·상태가 없고 역할은 `USER / ADMIN`이다. V1을 수정하지 않고 V2를 추가한다.

1. `departments`를 생성하고 기존 사용자 정리용 기본 부서 `미배정`을 준비한다. 공개 가입 목록에서는 이 부서를 제외한다.
2. 회원의 `department_id`와 `status`를 추가한다. 기존 사용자는 `미배정 / PENDING`으로 두고 실제 부서와 승인을 후속 지정한다. 자동 승인하지 않는다.
3. 기존 `USER`는 `EMPLOYEE`로 바꾼다. 기존 `ADMIN`도 이번 권한 모델 전환에서는 `EMPLOYEE`로 내린다. 부서가 확정되지 않은 과거 관리자에게 새 부서 관리 권한을 자동 부여하지 않는다.
4. 역할 기본값·허용값 제약을 새 세 역할로 교체한다. 상태·부서 FK·필수 조건을 추가한다.

`미배정`은 기존 행을 보존하기 위한 자리이며 전사 공개 범위나 최고관리자 권한을 뜻하지 않는다. 기존 회원이 없더라도 마이그레이션은 같은 순서로 적용할 수 있어야 한다.

## 이전 문서 업로드 ERD 기록

V3는 V2의 `SUPER_ADMIN → ADMIN`, `ADMIN → MANAGER`를 한 SQL 변경에서 변환한다. 승인 상태·비밀번호·부서 배정은 유지하며 V1/V2 원본은 변경하지 않는다.

아래는 삭제한 이전 backend의 설계·구현 기록이다. 새 백엔드에 테이블이나 API가 존재한다는 뜻이 아니다.

```mermaid
erDiagram
    DOCUMENTS {
        integer id PK
        text filename
        text content
    }
```

`backend.documents`는 파일명과 UTF-8 텍스트 내용을 저장합니다. `id`는 자동 생성되며 세 컬럼 모두 필수입니다. 현재 온보딩 ERD와의 관계는 정의되지 않았습니다. Flyway 적용 및 실제 DB 동작은 별도 확인이 필요합니다.

원본: [PJT Needle ERD](https://app.notion.com/p/414e1f6a336e803d9aa2c35e6e284779?pvs=204)

## 후속 온보딩 및 업무 ERD 초안

```mermaid
erDiagram
    EMPLOYEE ||..o{ TASK_ASSIGNMENT : receives
    TASK ||..o{ TASK_ASSIGNMENT : assigned
    TASK ||--o{ REFERENCE_ASSIGNMENT : has
    REFERENCE ||--o{ REFERENCE_ASSIGNMENT : linked

    EMPLOYEE {
        integer id PK
        text name
    }
    TASK {
        integer id PK
        text title
        text description
        text completion_criteria
    }
    TASK_ASSIGNMENT {
        integer id PK
        integer employee_id FK
        integer task_id FK
        timestamptz due_at
        jsonb confirmed_snapshot
    }
    REFERENCE {
        integer id PK
        text title
        text description
    }
    REFERENCE_ASSIGNMENT {
        integer task_id PK,FK
        integer reference_id PK,FK
    }
```

### 설계 메모

- `TASK_ASSIGNMENT`: `employee_id`와 `task_id`의 조합은 중복될 수 없습니다. 기한 `due_at`은 선택 사항입니다.
- `confirmed_snapshot`: 배정별로 마지막 확인 내용을 보관하는 설계 후보입니다. 미확인 상태에서는 비어 있으며, 구체적인 저장 형식은 API 설계에서 확정합니다.
- `REFERENCE_ASSIGNMENT`: `task_id`와 `reference_id`의 복합 기본 키로 동일 자료의 중복 연결을 막습니다.
- 참고 자료는 여러 업무에서 공유하며, 설명의 URL은 별도 컬럼 없이 화면에서 링크로 표시합니다. 첨부파일 보관 방식과 컬럼은 미정입니다.
- 이 초안의 `EMPLOYEE`는 사원 데이터 예시다. 후속 구현 시 별도 회원 테이블을 만들지 않고 위 `users`와 업무 배정을 연결하도록 갱신한다.
