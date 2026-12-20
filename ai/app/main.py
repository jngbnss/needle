from app.internal_document_tools import install_document_tools
from fastapi import FastAPI, HTTPException
from fastapi.responses import JSONResponse
from httpx import HTTPError
from pydantic import BaseModel, Field
from psycopg import Error as DatabaseError
from contextlib import asynccontextmanager

from app.database import check_database_connection
from app.dev_chat import install_dev_chat
from app.model_runtime import configured_runtime
from app.internal_chat import install_internal_chat
from app.internal_index import install_internal_index
from app.services.ollama import OllamaClient


class Utf8JSONResponse(JSONResponse):
    media_type = "application/json; charset=utf-8"


class ChatTestRequest(BaseModel):
    question: str = Field(min_length=1, max_length=2_000)


class ChatTestResponse(BaseModel):
    model: str
    answer: str


def create_app(*, warm_models=None) -> FastAPI:
    runtime = configured_runtime(warm_models)

    @asynccontextmanager
    async def lifespan(app):
        if runtime:
            runtime.start()
        try:
            yield
        finally:
            if runtime:
                await runtime.close()

    app = FastAPI(title="AI Onboarding API", default_response_class=Utf8JSONResponse, lifespan=lifespan)
    app.state.model_runtime = runtime
    ollama_client = OllamaClient.from_environment()
    install_dev_chat(app)
    install_internal_chat(app)
    install_internal_index(app)
    install_document_tools(app)

    @app.get("/health")
    def health() -> dict[str, str]:
        return {"status": "ok"}

    @app.get("/health/models")
    async def models_health():
        if runtime is None:
            return Utf8JSONResponse({"status": "disabled"}, status_code=503)
        ready = await runtime.is_ready()
        return Utf8JSONResponse({
            "status": "ready" if ready else runtime.status,
            "errorCode": runtime.error_code,
            "idleSeconds": runtime.keep_seconds,
            "preparationSeconds": runtime.preparation_seconds,
        }, status_code=200 if ready else 503)


    @app.get("/health/db")
    async def database_health() -> dict[str, str]:
        try:
            await check_database_connection()
        except (DatabaseError, ValueError) as exc:
            raise HTTPException(status_code=503, detail="AI database unavailable") from exc
        return {"status": "ok"}


    @app.post("/api/v1/chat/test", response_model=ChatTestResponse)
    async def chat_test(request: ChatTestRequest) -> ChatTestResponse:
        try:
            answer = await ollama_client.generate(request.question)
        except (HTTPError, RuntimeError) as exc:
            raise HTTPException(status_code=502, detail="Ollama request failed") from exc

        return ChatTestResponse(model=ollama_client.model, answer=answer)

    return app


app = create_app()
