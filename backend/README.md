# Needle 백엔드 — 실행 기반과 회원가입

Java 21 · Spring Boot 4.1.3 · Gradle Wrapper · PostgreSQL 17 · Flyway.
health, 회원가입·로그인·CSRF·내 정보·로그아웃 및 관리자 가입 승인·부서 등록 API를 구현했다. 문서·채팅은 후속 단계다.
회원가입은 부서 없이 신청할 수 있다. 미배정·승인 대기로 저장하며, 관리자가 실제 부서를 지정해 승인하면 로그인할 수 있다.
최초 관리자 생성과 승인 화면 안내는 [인증 연결 기록](../docs/backend/ADMIN_APPROVAL_AUTH_FLOW.md)을 참고한다.
이전 backend 코드를 복사하지 않았다. API 계약과 테스트 범위는 [회원가입 문서](../docs/api/AUTH_API.md), [리뷰 기록](../docs/backend/SIGNUP_REVIEW.md)을 참고한다.

## 엔티티 학습용 기본 환경

- `spring-boot-hibernate`로 순수 JPA의 `EntityManager`를 사용한다. Spring Data JPA는 추가하지 않았다.
- Lombok은 main/test의 `compileOnly`와 `annotationProcessor`에 설정했다.
- 입력 검증을 위한 Bean Validation 의존성도 준비했다.
- Hibernate의 `ddl-auto`는 `validate`다. 테이블 변경은 Flyway SQL로만 한다.
- `open-in-view`는 껐다. DB 작업은 서비스의 트랜잭션 안에서 진행한다.
- IntelliJ에서 `backend/build.gradle`을 Gradle 프로젝트로 연결하고 Gradle JVM은 Java 21, 배포본은 Wrapper를 사용한다. Lombok 플러그인과 annotation processing이 활성화되어 있어야 한다.
- 작성 중인 엔티티에 ID가 없거나 대응 테이블이 아직 없으면 컴파일 성공과 별개로 서버 시작은 실패할 수 있다. 엔티티·마이그레이션을 완성한 뒤 DB 통합 테스트를 실행한다. 이를 피하려고 스키마 자동 생성을 켜지 않는다.

## Docker로 실행

Docker Desktop이 실행 중이어야 한다. 저장소 루트에서:

```powershell
cd backend
Copy-Item .env.example .env
```

`.env`의 `BACKEND_DB_PASSWORD`를 로컬 개발용 비밀번호로 바꾼다.

```powershell
docker compose up --build -d
Invoke-RestMethod http://localhost:8080/api/health
```

정상 응답은 `status`가 `UP`인 JSON이다. Spring의 `groups` 필드가 함께 포함될 수 있다.
PostgreSQL 연결도 확인하며 내부 연결 정보는 노출하지 않는다.
첫 실행은 이미지·Gradle 의존성 다운로드와 빌드 시간이 필요하다.

```powershell
docker compose logs backend
docker compose down
```

`down` 후 다시 시작해도 DB 볼륨과 데이터는 유지된다. `down -v`는 데이터를 삭제하므로 평소 실행 절차에 넣지 않는다.
볼륨 생성 후 `.env`의 비밀번호만 바꾸면 기존 DB 비밀번호가 변경되지 않는다.

## 로컬 Java로 개발·테스트

Java 21이 필요하다. 아래 명령은 모두 `backend/`에서 같은 PowerShell 세션으로 실행한다.

```powershell
# backend/.env에 설정한 값과 같게 지정한다. Gradle은 .env를 자동으로 읽지 않는다.
$env:BACKEND_DB_PASSWORD = '본인이 설정한 로컬 개발 비밀번호'
docker compose up -d db
.\gradlew.bat check bootJar
.\gradlew.bat bootRun
```

Docker로 실행 중인 backend가 8080을 사용한다면 `docker compose stop backend` 후 `bootRun`을 실행한다.
Linux/macOS에서는 환경변수를 `export`하고 `./gradlew`를 사용한다.
테스트는 실제 PostgreSQL에 연결한다. 전체 테스트는 **전용 임시 DB**에서 실행한다. 기존 업무 DB를 지정하지 않는다.
V1→V2 및 V2→V3 전환 테스트는 `needle_migration_test_<무작위값>` DB를 생성·제거하므로 테스트 계정에는 DB 생성 권한이 필요하다. CI의 임시 PostgreSQL 계정은 이를 충족한다.
테스트는 자체 부서·회원 데이터를 생성하고 정리한다. 부서 목록의 빈 배열 계약도 검사하므로 초기 데이터가 있는 공용 개발 DB는 적합하지 않다.

| 환경변수 | 기본값 / 설명 |
|---|---|
| BACKEND_DB_URL | `jdbc:postgresql://localhost:5435/needle_backend` |
| BACKEND_DB_PORT | Compose DB 포트, 기본 `5435`. 변경 시 로컬 Java의 BACKEND_DB_URL도 맞춘다 |
| BACKEND_DB_USER | `needle_backend` |
| BACKEND_DB_PASSWORD | 필수, 기본값 없음 |
| PORT | `8080` |

## DB와 기존 AI의 관계

백엔드 개발 DB는 `localhost:5435/needle_backend`이며 전용 `backend-data` 볼륨을 쓴다.
루트 Compose의 AI DB·Ollama·기존 데이터에는 손대지 않는다. 두 Compose 프로젝트는 각각 실행한다.
두 명이 새 서버를 처음 실행할 때 예전 백엔드 스키마나 Flyway 이력과 충돌하지 않도록 분리했다.
나중에 Spring이 기존 AI HTTP API를 호출한다. 백엔드와 AI DB 사이의 직접 JOIN은 하지 않는다.

Flyway가 V1에서 `backend.users`, V2에서 부서·회원 관계·승인 상태를 만든다. 기존 V1 파일은 수정하지 않는다. 기존 회원은 `EMPLOYEE / PENDING / 미배정`으로 전환되어 자동 승인·권한 승격되지 않는다.
개발 DB 계정은 전용 DB의 소유자다. 외부 운영 전에는 마이그레이션 계정과 앱 실행 계정의 권한을 분리한다.
로그인 성공 시 세션 ID를 교체하고 Spring Security 인증을 저장한다. 30분 무활동 시 만료된다. 회원가입은 승인 대기 상태를 저장할 뿐 로그인하지 않는다. CSRF 토큰 저장을 위한 비인증 세션은 생성될 수 있다.
프론트의 공통 요청 함수는 변경 요청 전에 CSRF 토큰을 조회해 첨부한다. 로그인 성공 후 토큰을 재조회한다. 요청을 자동 재시도하지 않는다.
V3에서 역할을 EMPLOYEE / MANAGER / ADMIN으로 통일한다. 기존 SUPER_ADMIN → ADMIN, 기존 ADMIN → MANAGER이며 계정 승인 상태는 바꾸지 않는다.
내 정보·로그아웃·가입 승인과 전체 브라우저 인증 흐름은 후속 범위다. 현재 로그인 PR을 운영 인증 전체 완료로 보지 않는다. HTTPS 배포에서는 SESSION_COOKIE_SECURE=true가 필요하다.

프론트의 기존 `/api` → `localhost:8080` 중계는 그대로 사용할 수 있다.
PR CI는 PostgreSQL 서비스로 테스트와 JAR 빌드를 수행한다.
