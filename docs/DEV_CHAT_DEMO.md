# AI 샘플 API 실행 안내

2026-12-04. AI팀 범위는 개발용 채팅 API와 가상 샘플 문서 준비까지다.
프론트 화면·CSS·호출 코드·중계 설정은 삭제/복원했으며 [프론트팀 요구사항](FRONTEND_CHAT_REQUIREMENTS.md)으로 전달한다.
별도 HTML 소스는 만들지 않았다. 기존 frontend/index.html은 유지하고 임시 화면의 빌드 산출물은 정리했다.

## 실행

최초 한 번 저장소 루트에서 .env.example을 .env로 복사하고 비밀번호를 채운다. 기존 .env는 덮어쓰지 않는다.
Docker Desktop을 켠 다음 CPU 기본 구성을 실행한다.

```powershell
docker compose -f compose.yaml -f compose.demo.yaml up --build -d
```

NVIDIA GPU 구성:

```powershell
docker compose -f compose.yaml -f compose.gpu.yaml -f compose.demo.yaml up --build -d
```

Ollama 모델 준비 후 needle_demo_chat DB를 만들고 식대·휴가 샘플을 인덱싱한 뒤 AI 서버를 실행한다.
식대는 근무일 하루 12,345원, 휴가 신청은 3영업일 전이라는 가상의 규정이다.
ollama-init, demo-db, demo-seed가 Exited(0)으로 끝나는 것은 정상이다.

## API 확인

개발 API는 http://127.0.0.1:8000/api/v1/chat/dev 이다. 예시 요청:

```powershell
$body = @{ question = '근무일 하루 식대는 얼마인가요?' } | ConvertTo-Json
Invoke-RestMethod -Method Post -Uri http://127.0.0.1:8000/api/v1/chat/dev -ContentType 'application/json; charset=utf-8' -Body ([System.Text.Encoding]::UTF8.GetBytes($body))
```

요청·응답·오류 형식은 [API 계약 v1](CHAT_API_CONTRACT.md)을 따른다.
서버 시작 시 두 모델을 백그라운드에서 메모리에 올린다. 준비 상태는 다음 경로로 확인한다.

```powershell
Invoke-RestMethod http://127.0.0.1:8000/health/models
```

두 모델이 함께 로딩돼 있으면 200/ready, 준비 중·해제·실패 상태는 503이다.
`/health`는 서버 실행만 확인하므로 모델 준비 여부와 다르다.
모델 준비는 최대 600초, 준비 후 질문 처리는 최대 240초다. 준비가 필요한 질문의 최대 합계는 840초다.
데모의 답변 모델 호출 자체는 210초, 일반 모델 클라이언트 기본값은 120초다.
두 모델은 마지막 사용 후 각각 300초 동안 유지되고, 쓰지 않으면 Ollama가 메모리에서 내린다.
다음 질문이 오면 다시 준비한다. 주기적으로 모델을 깨우는 작업은 없다.
동시 유지 설정은 메모리 여유가 있어야 성공한다. 두 모델의 실제 상주를 확인하지 못하면 503/NOT_READY를 반환한다.

## 설정과 샘플 DB

- 기본 Compose에서는 개발 API가 꺼져 있어 404다. compose.demo.yaml에서만 ENABLE_DEV_CHAT와 DEV_CHAT_DATABASE_URL을 설정한다.
- 연결 문자열은 URI 또는 libpq DSN이다. dbname=needle_demo_chat은 나머지 정보를 컨테이너의 PGHOST·PGUSER·PGPASSWORD에서 읽는다.
- 누락되거나 needle_demo_로 시작하지 않는 DB 설정은 일반 서비스 DB로 대체하지 않고 시작을 거절한다.
- 같은 샘플·모델로 재실행하면 재임베딩하지 않는다. 변경 시 지정된 샘플 ID만 원자적으로 교체한다.
- 개발 API는 loopback 전용이며 실제 회사 자료는 넣지 않는다.
- 권한 필터·정식 Spring API·SSE는 아직 후속 작업이다.

## 주요 코드

샘플 내부 API도 연결할 수 있다. 기본 비활성이며 [백엔드 연결 안내](backend/AI_CHAT_INTEGRATION.md)의 토큰 설정 후 사용한다.
`ai/app/internal_chat.py`가 `/api/v1/chat`의 서비스 인증·입력 검증·PUBLIC 제한을 처리한다.
프론트는 [별도 안내](frontend/AI_CHAT_INTEGRATION.md)에 따라 개발 API 중계 또는 Spring 연결을 구현한다.

- ai/app/dev_chat.py: 요청 검증, 답변 함수 연결, 응답 변환, 오류·동시 요청·시간 제한·취소 처리.
- ai/app/seed_demo.py: 가상 식대·휴가 문서 인덱싱과 중복 방지.
- ai/app/main.py: 개발 API를 앱에 연결하는 진입점.
- ai/app/model_runtime.py: 두 모델 미리 준비, 준비 작업 공유, 상주 확인, 준비 제한 시간 관리.
- ai/app/services/ollama.py: 환경변수로 모델 대기 시간 설정.
- ai/tests/test_dev_chat.py, test_seed_demo.py, test_ollama.py: 해당 기능 테스트.

## 검증 상태

AI·개발/내부 API·샘플 DB·모델 준비 테스트 106개 통과. 실제 샘플 두 건 저장·재실행 중복 방지·실패 시 기존 데이터 보존을 확인했다.
임시 프론트 테스트·화면·빌드 산출물은 삭제했다. 과거 프론트 검증 결과를 현재 구현 결과로 취급하지 않는다.
모델 준비·유휴 해제 후 재준비·준비 제한 시간·요청 취소는 별도 테스트로 검증한다.

2026-12-04 RTX 4060 8GB에서 두 모델 동시 GPU 상주를 확인했다. 시작 시 준비는 약 163초였다.
준비 후 첫 식대 질문은 약 46초, 같은 질문 재요청은 약 0.55초, 다른 휴가 질문은 약 3.53초였다.
각각 샘플 규정의 12,345원·3영업일을 답하고 문서 출처를 반환했다. 반복 질문의 캐시 효과가 포함된 단일 측정이며 일반적인 응답 속도·품질을 보장하지 않는다.
실제 5분 유휴 해제 후 HTTP 재요청은 별도로 측정하지 않았다. 해당 상태 전환과 재준비는 자동 테스트로 확인했다.

내부 API 추가 후에는 모델이 모두 내려간 상태를 확인하고 AI 서버를 재시작했다.
서버 시작 준비와 동시에 보낸 내부 질문은 약 108초 후 200으로 식대 답변·출처·동일 요청 ID를 반환했다(모델 준비 약 101초).
잘못된 서비스 토큰의 401, PUBLIC과 TEAM 혼합 범위의 503 NOT_READY도 실제 HTTP로 확인했다.
이는 서버 재시작을 포함한 측정이며, 같은 프로세스가 유휴 해제 후 질문을 받아 재준비하는 성능 측정과는 구분한다.
