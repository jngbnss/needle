# 팀원용 Ollama 실행 안내

확정일: 2026-12-03. **기본 방식은 Ollama도 Docker Compose로 실행하는 것이다. PC에 Ollama를 따로 설치할 필요가 없다.**

## 처음 실행

Docker Desktop의 Linux 컨테이너 엔진을 실행한다. 저장소 루트에서 최초 한 번 `.env.example`을 `.env`로 복사하고 비밀번호를 채운다. 기존 `.env`는 덮어쓰지 않는다.

```powershell
docker compose up --build -d
```

자동 실행 순서:

```text
PostgreSQL 준비 ─────────────────────┐
Ollama 실행 → 모델 준비 작업 완료 ──┴→ AI 서버 실행
```

- `bge-m3:latest`: 질문·문서 임베딩 모델.
- `qwen3:8b`: 답변 생성 모델.
- 첫 실행에 모델 다운로드 시간이 필요하다. AI 서버는 두 모델 준비 작업의 성공을 기다린다.
- 모델은 `ollama-models` 볼륨에 저장된다. 재실행 시 이미 준비된 모델은 다운로드를 건너뛴다.
- 기본 Compose는 CPU에서도 실행할 수 있다. 실제 응답 속도는 PC 성능에 따라 다르다.
- Ollama 병렬 실행은 1개, 동시에 유지할 모델 수는 2개다. 두 모델이 메모리에 함께 들어가야 전환 시 재로딩을 줄일 수 있다.
- 기본 Compose는 AI 기반 환경만 시작한다. [샘플 API 안내](DEV_CHAT_DEMO.md)의 demo override로 가상 문서 API를 준비한다. 화면은 [프론트팀 요구사항](FRONTEND_CHAT_REQUIREMENTS.md)에 따라 별도 구현한다.

## NVIDIA GPU가 있는 경우

NVIDIA 드라이버와 Docker의 GPU 지원을 먼저 준비한 다음 실행한다.

```powershell
docker compose -f compose.yaml -f compose.gpu.yaml up --build -d
```

GPU 옵션은 선택이다. CPU 전용 PC는 기본 명령을 사용한다.
GPU로 실행한 뒤 다시 생성·재시작할 때도 같은 두 Compose 파일을 지정한다.
다른 회사 GPU·macOS의 GPU 지원은 이 NVIDIA 설정이 적용된다고 가정하지 않는다.

## 상태 확인

```powershell
docker compose ps -a
docker compose logs --tail 20 ollama-init
docker compose exec ollama ollama list
Invoke-RestMethod http://localhost:8000/health/db
```

`ollama-init`이 `Exited (0)`이면 정상이다. 모델을 준비하고 종료하는 일회성 작업이다.
Ollama와 PostgreSQL이 healthy이고, AI 서버가 실행되어야 한다.
모델 목록은 준비 여부를 보여줄 뿐 GPU 사용이나 응답 품질까지 증명하지 않는다.
`/health`·`/health/db` 역시 전체 모델 준비·답변 품질을 검사하는 경로는 아니다.

AI 서버에서 내부 연결을 확인하려면:

```powershell
docker compose exec -T ai-server python -c "import httpx; r=httpx.get('http://ollama:11434/api/tags',timeout=5); r.raise_for_status(); print([m['name'] for m in r.json()['models']])"
```

Ollama의 11434 포트는 호스트에 공개하지 않는다. 같은 Compose 네트워크에서 서비스명으로 접속한다.
AI 서버 주소는 `http://ollama:11434`다. 기존 PC Ollama와 포트 충돌 없이 공존할 수 있지만, 쓰지 않는 PC 모델은 종료해 메모리를 확보한다.
AI HTTP 포트는 로컬 개발을 위해 loopback에만 바인딩한다. 팀 공용 배포는 별도의 인증·네트워크 설정이 필요하다.

## 자주 생기는 상황

| 상황 | 동작·대처 |
| --- | --- |
| 처음 실행, 다운로드 중 | 로그로 진행 확인. AI 서버가 아직 시작되지 않아도 정상 |
| 인터넷 끊김·잘못된 모델명·저장 공간 부족 | 모델 준비 작업 실패. 첫 AI 서버 시작을 막음. 원인 수정 후 같은 up 명령 재실행 |
| 이미 모델 있음 | show 검사 성공 시 다운로드 건너뜀. 오프라인에서도 기존 이미지·모델로 시작 가능 |
| 기존 PC 모델만 있음 | Docker 볼륨과 별도다. PC 모델을 자동 복사하지 않음 |
| 모델 이름 변경 | `.env`의 모델명 변경 후 같은 up 명령. 임베딩 모델 변경은 차원 호환·재인덱싱부터 검토 |
| 손상 모델·강제 새 버전 받기 | `docker compose exec ollama ollama pull 모델명`으로 명시적으로 다시 받기 |
| GPU 옵션인데 GPU 준비 안 됨 | Docker 시작 실패. GPU 설정을 바로잡거나 기본 CPU Compose로 실행 |
| GPU 메모리 부족·CPU가 느림 | 실행은 가능해도 답변 요청 실패/시간 초과 가능. 다른 모델 프로세스·장비 자원 확인 |
| 첫 질문이 특히 느림 | ollama-init은 파일을 준비하고, AI 서버는 별도 백그라운드 작업으로 두 모델을 메모리에 로딩함. /health/models로 완료 확인 |
| 모델 준비 중 시간 초과 | 준비는 기본 최대 600초. 질문 처리는 준비 후 최대 240초. 장비 자원과 모델 상태를 확인하고 다시 시도 |
| Docker만 재시작됨 | 재시작 정책은 의존성 검사를 다시 수행하지 않음. 삭제/변경 모델이 있다면 up 명령으로 초기화 재실행 |
| 앱 실행 후 Ollama 장애 | 시작 의존성은 장애 복구를 보장하지 않음. 요청에서 오류 처리 필요 |
| 모델 설치만 하고 문서 없음 | 문서를 별도 인덱싱해야 검색 가능. 백엔드 업로드와 자동 연결은 아직 없음 |

중지에는 `docker compose stop`을 사용한다. `docker compose down`도 기본적으로 모델·DB 볼륨을 보존한다.
**`down -v`는 DB와 모델을 삭제하므로 일반 종료 명령으로 사용하지 않는다.**
Docker 이미지 버전은 `0.40.12`로 고정했다. 모델 태그는 `.env.example` 기준이며, 태그가 같다고 향후 원격 파일까지 불변이라는 뜻은 아니다.

## 팀원별 설치 범위

자신의 PC에서 전체 AI 서비스를 실행하는 개발자는 Docker와 모델 저장 공간이 필요하다. Ollama 별도 설치는 필요 없다.
프론트가 가짜 응답만 쓰거나 팀 공용 서버를 호출한다면 로컬 모델은 필요 없다. 웹 사용자는 Ollama를 설치하지 않는다.

## 이번 구성의 실행 검증

2026-12-03, Windows Docker Desktop + NVIDIA RTX 4060(8 GB)에서 확인했다.

- 기본 CPU Compose와 GPU override의 설정 해석 통과. CPU 추론 성능은 측정하지 않았다.
- 빈 모델 볼륨에서 두 모델 자동 다운로드 성공, 재기동 때 기존 모델 재사용 확인.
- Docker 내부에서 GPU 인식 및 임베딩·답변 모델의 `100% GPU` 실행 확인.
- 가상 문서 인덱싱 → AI DB 검색 → 실제 Qwen3의 `12,345원` 답변까지 통과. 테스트 데이터는 정리했다.
- AI 테스트 46개 및 초기화 실패·재사용 테스트 4개 통과.
- 첫 구성의 첫 답변은 기존 120초 모델 호출 제한을 초과했다. 병렬 처리·동시 유지 모델을 각각 1로 제한한 뒤 전체 흐름을 재검증해 통과했다.
- 재검증에서도 답변 모델 초기 로딩 약 81초, 해당 생성 호출 약 110초가 걸렸다. 단일 샘플 결과이며 빠른 응답·다른 PC에서의 시간 제한 통과를 보장하지 않는다.

채팅 HTTP API·웹 UI·권한 필터·다수 질문 품질 평가는 이번 기동 검증 범위가 아니다.

## 모델을 메모리에 유지하기

`ai/app/model_runtime.py`가 서버 시작 때 답변·임베딩 모델을 준비한다.
`OLLAMA_MAX_LOADED_MODELS=2`로 두 모델의 동시 상주를 허용한다. 실제 RAM/VRAM이 부족하면 성공을 보장하지 않는다.
준비 작업은 `/api/ps`로 두 모델의 상주를 확인하며, 실패하면 개발 API는 503/NOT_READY를 반환한다.

- `.env`의 `OLLAMA_MODEL_IDLE_SECONDS=300`: 마지막 사용 후 유지 시간. 1~86400초.
- `OLLAMA_PREPARE_TIMEOUT_SECONDS=600`: 준비 작업의 한도. 1~1800초.
- Compose의 `ENABLE_MODEL_WARMUP=true`: 시작 시 준비 및 개발 API의 재준비 사용.
- `/health/models`: 200 ready 또는 503 warming/unloaded/failed/disabled. 확인 요청은 유지 시간을 늘리지 않는다.
- 준비 중에는 먼저 올린 모델이 만료되지 않게 유지 시간을 임시 연장한다. 기본 최대 900초이며, 준비 성공 후 300초로 되돌린다. 준비 실패 시에도 임시 유지 시간이 지나면 해제된다.
- 사용하지 않으면 Ollama가 각 모델을 자동 해제한다. 다음 질문은 재준비를 기다린다. 파일 다운로드는 반복하지 않는다.
- 질문 처리 전 두 모델의 유지 시간을 갱신해, 유휴 해제 직전 도착한 질문이 바로 모델을 잃는 상황을 줄인다. 준비 중 만료되면 같은 준비 제한 시간 안에서 다시 로딩한다.
- 메모리 부족 시 다른 프로그램을 종료하거나 더 작은 모델/장비 구성을 검토해야 한다. 자동으로 모델을 바꾸지 않는다.

2026-12-04 RTX 4060에서 두 모델 동시 `100% GPU` 상주와 준비 완료(약 163초)를 확인했다.
그때 전체 GPU 메모리는 7687/8188 MiB였다. 다른 프로그램 사용량도 포함하므로 모델만의 사용량은 아니다.
앞 절의 동시 유지 1개 결과는 이전 설정의 측정 기록이다.

## 공식 참고 자료

- [Ollama Docker 실행](https://docs.ollama.com/docker)
- [Ollama 모델 미리 로딩·유지 시간·동시 상주](https://docs.ollama.com/faq)
- [Compose 시작 순서와 완료 조건](https://docs.docker.com/compose/how-tos/startup-order/)
- [Compose NVIDIA GPU 설정](https://docs.docker.com/compose/how-tos/gpu-support/)
