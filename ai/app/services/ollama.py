import os
from math import isfinite

import httpx
from app.model_runtime import idle_seconds


class OllamaClient:
    def __init__(self, base_url: str, model: str, timeout_seconds: float = 120.0) -> None:
        if not isfinite(timeout_seconds) or not 1 <= timeout_seconds <= 240:
            raise ValueError("Ollama 대기 시간은 1~240초여야 합니다.")
        self.base_url = base_url.rstrip("/")
        self.model = model
        self.timeout_seconds = timeout_seconds
        self.keep_seconds = idle_seconds()

    @classmethod
    def from_environment(cls) -> "OllamaClient":
        return cls(
            base_url=os.getenv("OLLAMA_BASE_URL", "http://localhost:11434"),
            model=os.getenv("OLLAMA_CHAT_MODEL", "qwen3:8b"),
            timeout_seconds=float(os.getenv("OLLAMA_CHAT_TIMEOUT_SECONDS", "120")),
        )

    async def generate(self, question: str) -> str:
        payload = {
            "model": self.model,
            "prompt": question,
            "stream": False,
            "think": False,
            "keep_alive": f"{self.keep_seconds}s",
            "options": {"temperature": 0, "num_predict": 128},
        }

        async with httpx.AsyncClient(timeout=self.timeout_seconds) as client:
            response = await client.post(f"{self.base_url}/api/generate", json=payload)
            response.raise_for_status()

        answer = response.json().get("response", "").strip()
        if not answer:
            raise RuntimeError("Ollama returned an empty response")
        return answer
