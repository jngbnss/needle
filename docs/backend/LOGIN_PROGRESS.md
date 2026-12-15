# 로그인 작업 진행 기록

## PR 준비 반영 — 2026-12-15

- 로그인 이메일 정규화를 DTO 생성 시점으로 이동하고 공백·대문자 회귀 테스트 추가.
- 프론트 공통 요청에 CSRF 조회·헤더 첨부·쿠키 전달 연결. 토큰 조회 실패 시 변경 요청 차단, 자동 재전송 없음.
- 로그인 후 토큰 재조회, 회원가입 부서 선택·departmentId 전송·승인 대기 안내 연결.
- 역할 이름을 EMPLOYEE/MANAGER/ADMIN으로 통일. V3에서 기존 SUPER_ADMIN→ADMIN, 기존 ADMIN→MANAGER로 변환하며 V1/V2는 유지.
- PostgreSQL 17 임시 DB에서 백엔드 82개 테스트 통과, 실패·오류·건너뜀 0. check/bootJar 성공.
- 프론트 182개 테스트·프로덕션 빌드 성공. 린트는 기존 AuthContext Fast Refresh 경고 1개, 오류 없음.
- 내 정보·로그아웃·관리자 승인 API와 실제 브라우저 전체 인증 흐름은 다음 범위.
- 사용자 추가 지시에 따라 검증한 변경을 커밋·푸시하고 PR 생성 예정. 아래 이전 기록의 PR 미생성 지시는 당시 상태이며 이후 요청으로 변경됨.
- 원격 main에 #1/#2가 미병합이므로 main+signup을 포함한 로그인 전 기준 브랜치 base/login-session을 두고 이번 변경만 비교한다. #1/#2 병합 후 main으로 PR 대상을 바꿔 최종 검토한다. 기존 PR은 임의 병합하지 않는다.

## 최신 상태 — 2026-12-15 22:44:30 KST

- 2-2 로그인·세션·CSRF의 1/6~5/6 코드 작성 및 6/6 백엔드 자동 테스트·빌드 검증 완료.
- 검증 명령: `backend/gradlew.bat check bootJar --continue`.
- 실제 PostgreSQL 17 전용 임시 DB에서 전체 78개 테스트 통과: 실패 0, 오류 0, 건너뜀 0.
- 구성: 로그인 통합 9개, 회원가입 통합 61개, 서버/DB 3개, 마이그레이션 전환 1개, 비밀번호 설정 1개, 예외 처리 3개.
- 실행 JAR `backend/build/libs/needle-backend.jar` 생성 성공. `git diff --check` 통과.
- 발견·수정: CSRF 거절 오류의 내부 ERROR 디스패치가 인증 검사에 다시 막혀 403 대신 401로 바뀌던 문제. SecurityConfig에서 DispatcherType.ERROR를 허용해 원래 오류 응답 유지.
- 기존 회원가입 테스트는 별도 쿠키와 정상 CSRF 토큰으로 요청하도록 갱신. 가입 성공 후 보호된 API 접근이 여전히 401인지 검사해 자동 로그인되지 않음을 확인.
- 잘못된 PUT 회원가입 요청의 테스트는 현재 POST만 공개하는 보안 정책에 맞게 비로그인 401 검증으로 변경.
- 임시 DB 컨테이너는 검증 후 삭제. 기존 사용자 DB 및 다른 컨테이너는 변경하지 않음.
- 프론트 CSRF 연결, 실제 브라우저 전체 인증 흐름, 2-3 내 정보/2-4 로그아웃/2-5 관리자·가입 승인 기능은 이번 완료 범위가 아님.
- 사용자 지시: PR을 바로 올리지 않고 오류 수정·검증 후 대기. 커밋·푸시·PR 생성하지 않음.

## 최초 기록 — 아래는 당시 진행 상태

- 기록 시각: 2026-12-15 14:29:51 KST (Asia/Seoul)
- 저장소: C:\aiOnboarding\needle
- 작업 브랜치: feat/login-session
- 전체 작업: 2-2 로그인·세션 생성·CSRF 처리
- 현재 위치: 4/6 코드 작성까지 진행, 5/6 시작 전
- 로컬 파일을 읽어 확인한 기록이며 컴파일·테스트·HTTP 실행 검증은 아직 하지 않음.
- 이 기록을 남기는 과정에서 구현 코드 수정, 커밋, 푸시는 하지 않음.

## 진행한 내용

1. 로그인 요청·응답 정의: DTO 패키지에 LoginRequest, LoginResponse 작성. 기존 SignupRequest, SignupResponse도 dto로 이동.
2. 회원 조회·비밀번호 확인: UserRepository.findByEmail과 AuthService.authenticate 작성. 람다 대신 if문 사용. 회원 없음/비밀번호 불일치는 빈 Optional 반환.
3. 승인 상태 확인: ACTIVE가 아니면 AccountPendingException 발생. GlobalExceptionHandler에서 403 / ACCOUNT_PENDING 응답 처리.
4. 로그인 API·세션 기록: AuthController에 POST /api/auth/login 추가. 인증 실패는 401 / INVALID_CREDENTIALS, 성공은 회원 정보 응답. LOGIN_USER 속성에 SessionUser(id) 저장. 기존 세션이 있으면 세션 ID 변경.

## 아직 끝나지 않은 사항

- SecurityConfig는 @Configuration만 있는 빈 클래스임.
- 현재 의존성에는 비밀번호 암호화 도구만 있으며 Spring Security 전체 보안 의존성은 아직 추가하지 않음.
- LOGIN_USER 저장만으로 Spring Security 인증이 성립하지 않음. 인증 컨텍스트와 세션 저장 연결 필요.
- CSRF 토큰 발급·검사·로그인 성공 시 토큰 처리 및 프론트 전송 연결 미구현.
- 로그인 통합 테스트 파일 LoginIntegrationTests는 아직 작성하지 않음.
- 전체 2-3 내 정보 조회, 2-4 로그아웃, 2-5 최초 관리자/가입 승인, 2-6 프론트 전체 인증 연결은 이후 범위.
- 프론트와 백엔드 역할 이름 불일치(프론트 EMPLOYEE/MANAGER/ADMIN, 백엔드 EMPLOYEE/ADMIN/SUPER_ADMIN)는 별도 확인 필요.
- 기존 로컬 변경과 스테이징 상태를 유지함. SignupIntegrationTests에도 기존 로컬 수정이 있으나 이 기록에서는 변경·검증하지 않음.

## 다음: 5/6 보안 설정·CSRF (4개 단위, 기존 파일 4개 수정 예정)

1. build.gradle: Spring Security 의존성 추가.
2. SecurityConfig.java: 공개/보호 주소, 인증 실패 응답, CSRF 검사 등 보안 정책 설정.
3. AuthController.java: Spring Security 인증 컨텍스트와 세션 저장 연결, CSRF 토큰 조회 및 로그인 성공 시 토큰 처리 연결.
4. application.yaml: 세션 만료 시간 및 쿠키 설정.

위 내용은 구현 계획이며 테스트 과정에서 필요한 파일 범위는 조정될 수 있음. Spring Security 추가 후 기존 회원가입 테스트도 CSRF 정책에 맞게 조정·검증해야 함. 프론트의 CSRF 토큰 조회·전송은 별도 연결 필요.

## 이후: 6/6 테스트·정리

- 로그인 성공/실패, 승인 대기, 세션 생성·ID 변경·후속 요청 인증, CSRF 누락/오류/정상 및 기존 회원가입 회귀 검증.
- 테스트 통과 전에는 로그인 기능 전체 완료로 보지 않음.

## 진행 방식

- 사용자가 직접 코드를 입력하고, assistant는 목적 설명·코드 제시·리뷰를 담당.
- 람다 없이 설명하고 작성.
- 전체 코드를 요청하면 추가·수정 메서드 위에만 주석으로 변경 표시.
- 다음 대화에서는 5/6의 ① build.gradle 의존성 추가부터 진행. 이번 기록 시점에는 시작하지 않음.
