import asyncio
import os
import time

import httpx


def model_name(value):
    return value if ":" in value.rsplit("/", 1)[-1] else f"{value}:latest"


def idle_seconds():
    value = int(os.getenv("OLLAMA_MODEL_IDLE_SECONDS", "300"))
    if not 1 <= value <= 86400:
        raise ValueError("모델 유지 시간은 1~86400초여야 합니다.")
    return value


class ModelPreparationError(RuntimeError):
    pass


class ModelPreparationTimeout(ModelPreparationError):
    pass


class ModelRuntime:
    """두 모델의 준비를 공유하고, 준비 완료와 단순 서버 실행을 구분한다."""

    def __init__(self, base_url, chat_model, embedding_model, *, keep_seconds=300, prepare_timeout=600):
        if not 1 <= keep_seconds <= 86400 or not 1 <= prepare_timeout <= 1800:
            raise ValueError("모델 준비·유지 시간 설정이 올바르지 않습니다.")
        self.base_url = base_url.rstrip("/")
        self.chat_model, self.embedding_model = model_name(chat_model), model_name(embedding_model)
        self.keep_seconds, self.prepare_timeout = keep_seconds, prepare_timeout
        self.task = None
        self.lock = asyncio.Lock()
        self.status = "unloaded"
        self.error_code = None
        self.preparation_seconds = None

    @classmethod
    def from_environment(cls):
        return cls(
            os.getenv("OLLAMA_BASE_URL", "http://localhost:11434"),
            os.getenv("OLLAMA_CHAT_MODEL", "qwen3:8b"),
            os.getenv("OLLAMA_EMBEDDING_MODEL", "bge-m3:latest"),
            keep_seconds=idle_seconds(),
            prepare_timeout=float(os.getenv("OLLAMA_PREPARE_TIMEOUT_SECONDS", "600")),
        )

    async def resident_models(self):
        async with httpx.AsyncClient(timeout=5.0) as client:
            response = await client.get(f"{self.base_url}/api/ps")
            response.raise_for_status()
        models = response.json()["models"]
        if not isinstance(models, list):
            raise ValueError("Invalid resident model list")
        return {model_name(model.get("name", model.get("model"))) for model in models}

    async def is_ready(self):
        try:
            models = await self.resident_models()
            ready = {self.chat_model, self.embedding_model} <= models
        except (httpx.HTTPError, ValueError, KeyError, TypeError, AttributeError):
            ready = False
        if ready:
            self.status, self.error_code = "ready", None
        elif self.status == "ready":
            self.status = "unloaded"
        return ready

    async def _load(self, client, keep_seconds):
        # 로딩 중 첫 모델이 만료되지 않도록 임시로 긴 유지 시간을 준다.
        response = await client.post(f"{self.base_url}/api/generate", json={
            "model": self.chat_model, "prompt": "", "stream": False,
            "think": False, "keep_alive": f"{keep_seconds}s",
        })
        response.raise_for_status()
        if response.json().get("done") is not True:
            raise ValueError("Chat model preparation did not complete")
        response = await client.post(f"{self.base_url}/api/embed", json={
            "model": self.embedding_model, "input": "모델 준비 확인",
            "keep_alive": f"{keep_seconds}s", "truncate": True,
        })
        response.raise_for_status()
        vectors = response.json().get("embeddings")
        if not isinstance(vectors, list) or len(vectors) != 1 or len(vectors[0]) != 1024:
            raise ValueError("Embedding model preparation did not complete")

    async def _prepare(self):
        self.status, self.error_code = "warming", None
        started = time.monotonic()
        try:
            async with asyncio.timeout(self.prepare_timeout):
                async with httpx.AsyncClient(timeout=self.prepare_timeout) as client:
                    if not await self.is_ready():
                        await self._load(client, self.keep_seconds + int(self.prepare_timeout))
                        if not await self.is_ready():
                            raise ModelPreparationError("MODELS_NOT_RESIDENT")
                    # 준비 성공 후 실제 유휴 해제 시간을 적용한다. 이미 로딩돼 있어야 한다.
                    await self._load(client, self.keep_seconds)
                    if not await self.is_ready():
                        raise ModelPreparationError("MODELS_NOT_RESIDENT")
        except (TimeoutError, httpx.TimeoutException):
            self.status, self.error_code = "failed", "MODEL_PREPARATION_TIMEOUT"
            raise ModelPreparationTimeout(self.error_code) from None
        except asyncio.CancelledError:
            self.status = "unloaded"
            raise
        except (httpx.HTTPError, ValueError, KeyError, TypeError, AttributeError, ModelPreparationError):
            self.status, self.error_code = "failed", "MODELS_NOT_READY"
            raise ModelPreparationError(self.error_code) from None
        finally:
            self.preparation_seconds = round(time.monotonic() - started, 3)

    def start(self):
        if self.task is None or self.task.done():
            self.task = asyncio.create_task(self._prepare())
            # 서버 시작 작업을 기다리는 요청이 없어도 예외를 회수한다.
            self.task.add_done_callback(lambda task: None if task.cancelled() else task.exception())
        return self.task

    async def ensure_ready(self):
        async with self.lock:
            task = self.start()
        # 질문 하나를 취소해도 다른 요청이 공유하는 모델 준비는 중단하지 않는다.
        await asyncio.shield(task)

    async def close(self):
        if self.task and not self.task.done():
            self.task.cancel()
            await asyncio.gather(self.task, return_exceptions=True)


def configured_runtime(enabled=None):
    if enabled is None:
        flag = os.getenv("ENABLE_MODEL_WARMUP", "false").lower()
        if flag not in ("true", "false"):
            raise ValueError("ENABLE_MODEL_WARMUP는 true 또는 false여야 합니다.")
        enabled = flag == "true"
    return ModelRuntime.from_environment() if enabled else None
