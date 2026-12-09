# AI Onboarding API

The AI service lives in `ai/`, alongside `backend/` and `frontend/`.
The internal Python package remains `app`, so the server entry point is
`app.main:app`.

```text
ai/
  app/              FastAPI application and services
  tests/            Python unit tests
  requirements.txt  Python dependencies
  Dockerfile        AI service image
  .dockerignore     AI image build exclusions
  README.md         This guide
```

Run all commands below from the repository root, which contains `compose.yaml`,
`.env.example`, and `db/`. Docker builds the AI image using `ai/` as its context.

## Prerequisites

- Docker Engine 29.6.1 or compatible
- Docker Compose v5.3.0 or compatible
- Container Python 3.11
- FastAPI 0.162.2
- Docker downloads Ollama 0.40.12 and prepares `qwen3:8b` and `bge-m3:latest`.
- NVIDIA GPU acceleration is optional; use the GPU Compose override below.

Python and project packages run inside the container. A local Python virtual
environment is not required.

## Start the development server

Create the local environment file once:

```powershell
Copy-Item .env.example .env
```

Replace every `replace-with-...` value in `.env`. The `.env` file is ignored
by Git.

```powershell
docker compose up --build -d
```

Ollama and model downloads are included. The AI server waits for PostgreSQL
health and successful model initialization. Existing models are kept in the
`ollama-models` volume and reused. The first start needs internet and time to
download the image and models. The default command runs without a GPU requirement.

For a Docker host with NVIDIA GPU support:

```powershell
docker compose -f compose.yaml -f compose.gpu.yaml up --build -d
```

See [team setup and troubleshooting](../docs/OLLAMA_TEAM_SETUP.md).

Run the same command after changing application code so the image includes the
latest source.

Check container status:

```powershell
docker compose ps
```

Check the API:

```powershell
Invoke-RestMethod http://localhost:8000/health
```

Expected result:

```text
status
------
ok
```

## PostgreSQL schemas and accounts

The PostgreSQL container creates two isolated work areas on its first start:

- `backend` schema, owned by `backend_user`
- `ai` schema, owned by `ai_user`

Each account can create objects only in its own schema. PostgreSQL data is
stored in the named Docker volume `postgres-data` and survives container
restarts. The default host port is `5433` to avoid conflicts with an existing
local PostgreSQL service; containers use port `5432` internally.

Check PostgreSQL status:

```powershell
docker compose ps postgres
```

Initialization scripts run only when the database volume is empty. Later
schema changes must use migrations instead of editing an already-run script.

The `vector` extension is enabled automatically for a new database. To enable
it in an existing local database volume, run:

```powershell
Get-Content -Raw db/init/02-enable-vector.sql | `
  docker compose exec -T postgres `
  psql -U postgres -d ai_onboarding -v ON_ERROR_STOP=1
```

Confirm the extension:

```powershell
docker compose exec -T postgres `
  psql -U postgres -d ai_onboarding `
  -c "SELECT extname, extversion FROM pg_extension WHERE extname = 'vector';"
```

API documentation is available at <http://localhost:8000/docs>.

## Run tests

Run the automated tests in the same Docker Python environment used by the
application:

```powershell
docker compose run --rm --build `
  -v "${PWD}\ai\tests:/workspace/tests:ro" `
  ai-server python -m unittest discover -s tests -v
```

This command skips database integration cases unless both
`NEEDLE_TEST_DATABASE_URL` and `NEEDLE_DEMO_TEST_DATABASE_URL` are supplied to the
test container. Use separate initialized test databases, never the application
or running demo database. The seed test database name must start with
`needle_demo_test_` and its `ai.document_chunks` table must be empty. Initialize
both test databases with `db/init/02-enable-vector.sql` and
`db/init/03-create-document-chunks.sql`, using the existing database administrator.
Connection strings can use `dbname=...` with the container's existing PG
environment variables. Pass the two variables with `docker compose run -e`.
The full local verification ran 106 tests without skips against both isolated
test databases; do not report a skipped database case as a successful integration.

Docker model-initialization cases (both models missing, already present, and
either download failing) use the real Compose shell command with a fake model
CLI, without downloading models during the test:

```powershell
python -m unittest discover -s infra/tests -v
```

This infrastructure check requires host Python and Docker. It does not test GPU
inference or the future HTTP chat contract. That contract and its pending edge
cases are documented in [CHAT_API_CONTRACT.md](../docs/CHAT_API_CONTRACT.md).

## Test the Ollama connection

Ollama runs inside Compose. The AI container connects to `http://ollama:11434`.
No host Ollama installation or exposed Ollama port is required. Confirm both
models have been prepared:

```powershell
docker compose logs --tail 20 ollama-init
docker compose exec ollama ollama list
```

```powershell
$body = @{ question = "한 문장으로 자기소개해줘." } | ConvertTo-Json
Invoke-RestMethod `
  -Method Post `
  -Uri http://localhost:8000/api/v1/chat/test `
  -ContentType "application/json; charset=utf-8" `
  -Body $body
```

## AI database connection and document search

Docker Compose passes `PGHOST=postgres`, `PGPORT=5432`, `PGDATABASE`,
`PGUSER=ai_user`, and `PGPASSWORD` to the AI container. Database name and
password come from the root `.env`. The backend's separate database is unchanged.
`app.database.get_database_url()` reads this configuration for storage or search.
Do not print the returned connection string because it contains the password.

For an existing database volume, apply the AI table permissions once from the
repository root (this does not delete data):

```powershell
Get-Content -Raw db/init/04-grant-ai-chunks.sql | docker compose exec -T postgres sh -c 'psql -U "$POSTGRES_USER" -d "$POSTGRES_DB" -v ON_ERROR_STOP=1'
docker compose up --build -d ai-server
Invoke-RestMethod http://localhost:8000/health/db
```

The database health endpoint returns 200 only when the AI account can connect
and read the chunks table; connection failures return 503 without credentials.

Run a development search after indexing documents:

```powershell
docker compose exec ai-server python -m app.search "식대 얼마야?" --top-k 5
```

This command uses the configured Ollama embedding model and AI database. It
searches all stored chunks; document permission/version filters are separate work.
It returns search results, not generated answers, and does not expose a public
search API.

Search integration tests require an empty dedicated database whose name starts
with `needle_test_`. Set `NEEDLE_TEST_DATABASE_URL` inside the test container,
and initialize `vector`, schema `ai`, and the chunks table with AI account
permissions first. Never point tests at the application database. Without this
variable the database integration tests are skipped; unit tests still run.

## Answer generation functions

`app.services.answer_generator` provides two functions:

- `build_answer_prompt(question, chunks)` combines the question, retrieved text,
  and answer instructions into a prompt string without calling a model.
- `await generate_answer(question, database_url, embedding_client, ollama_client,
  top_k=5)` searches documents, builds the prompt, and asks Ollama for a complete
  answer. Pass the connection information from `get_database_url()` and clients
  created with `EmbeddingClient.from_environment()` and
  `OllamaClient.from_environment()`.

The result is `{"answer": "...", "sources": [...]}`. If search returns no chunks,
the function returns the no-evidence message and an empty sources list without
calling the answer model. Otherwise, `sources` contains the chunks supplied to
the model; these are reference candidates, not verified citations for each claim.
The prompt asks the model to refuse when retrieved text lacks the answer, but
this instruction does not guarantee factual accuracy or resistance to document
instructions. Search and model errors propagate to the caller.

These functions are connected to the opt-in `/api/v1/chat/dev` endpoint.
See [the sample API guide](../docs/DEV_CHAT_DEMO.md) for the separate database
and startup commands. The temporary frontend has been removed; requirements
are handed to the frontend team in [this document](../docs/FRONTEND_CHAT_REQUIREMENTS.md).
Production API integration, SSE,
permission/version filtering, and broader answer-quality evaluation remain
separate work. `/api/v1/chat/test` remains a direct Ollama connection test.

## View logs

The opt-in `/api/v1/chat` route is now available for Spring integration against
the isolated sample DB. It requires `ENABLE_INTERNAL_CHAT=true`, the dev-chat
service and a 32–256 character printable ASCII `AI_SERVICE_TOKEN`.
Only PUBLIC sample scopes can execute; private/mixed scopes return 503 without
searching. This does not implement production permission filters.
See [backend handoff](../docs/backend/AI_CHAT_INTEGRATION.md) and
[frontend handoff](../docs/frontend/AI_CHAT_INTEGRATION.md).
When enabled, `/openapi.json` describes its request, response and header auth.

Compose enables background preparation of both Ollama models. `/health/models`
returns 200 only while both models are resident; `/health` is only liveness.
`OLLAMA_MODEL_IDLE_SECONDS` defaults to 300. Each use refreshes the model's idle
expiry; after eviction, the next dev-chat request prepares the models again.
Preparation has a separate 600-second budget (`OLLAMA_PREPARE_TIMEOUT_SECONDS`),
followed by the existing 240-second question budget. Both models must fit in the
available memory. See [model setup](../docs/OLLAMA_TEAM_SETUP.md).

```powershell
docker compose logs -f ai-server
```

## Stop the environment

```powershell
docker compose down
```

This preserves database and model volumes. Do not use `down -v` for ordinary
shutdown: it deletes both data and downloaded models. Use the same GPU override
files when recreating services with GPU acceleration.
