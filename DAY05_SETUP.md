# Day 5 — Groq and policy RAG (Windows PowerShell)

Day 4 passed 34 automated tests and 7 manual workflow checks. Begin on feature/day05-ai-foundation from the verified Day 4 merge. The incremental patch contains AI-service files, synthetic policy Markdown and project documentation. No Java sources or applied V1–V3 migrations change. Preserve actual .env files and local edits.

## What is being implemented?
- Real Groq provider only; HTTPX sends structured Chat Completions requests to Groq, Pydantic validates the JSON response. The user supplies the key locally. Automated tests use HTTPX MockTransport, never a runtime mock provider or live key.
- Separate PostgreSQL schema ai, role exceptiondesk_ai_app and explicit checksum-tracked SQL migration. No pgvector extension: JSONB arrays contain normalized 384-dimensional BGE embeddings, exact cosine in Python. This is appropriate only for the bounded demonstration corpus.
- Markdown or plain text ingestion via JSON content, deterministic <=1000-character windows with 150-character overlap, SHA-256 content hash, immutable policy version, transactionally stored document and chunks. Exact duplicates replay; mismatched code/version yields 409. The highest version per policy code is active for retrieval.
- Positive-IDF BM25 implemented explicitly with standard Python (the previously installed rank-bm25 package is not required). Cosine similarity and BM25 independently rank, RRF fuses ranks with k=60. The score is a ranking metric, NOT a confidence or a calibrated probability.
- Four intentionally fictional demo policies. Policy retrieval is not a model answer, and no LLM calls occur during ingestion or retrieval.
- Internal HTTP endpoints require shared secret. Day 7 will connect Java authorization and replace the Day 4 mock workflow. Keep FastAPI on loopback for Day 5.

## 1. Apply and run offline tests

Stop Spring Boot if not needed. Extract the ZIP into the repository root, review PATCH_MANIFEST.md and git diff. Check that the custom venv is ignored by Git:
```powershell
git check-ignore ai-service/.desk/
git ls-files ai-service/.desk
git status --short
cd ai-service
. .\.desk\Scripts\Activate.ps1
python -m pip check
python -m pytest -q
```
Expected 23 tests (1 original + 22 new). If pytest is missing, activate the correct .desk environment first. If any dependency is missing, use `python -m pip install -r requirements.txt`. If git ls-files returns anything for .desk, remove only the venv from the index with `git rm -r --cached -- ai-service/.desk` from the repo root; do not delete the local venv. Check prior history for accidentally exposed secrets and rotate exposed credentials. A warning about Starlette/HTTPX TestClient is not a test failure.

## 2. Provision PostgreSQL schema and separate AI role

Do not use postgres or exceptiondesk_app credentials in FastAPI. Use the existing exceptiondesk database. Once only, as PostgreSQL administrator in psql/SQL Shell:
```sql
CREATE ROLE exceptiondesk_ai_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOINHERIT;
\password exceptiondesk_ai_app
GRANT CONNECT ON DATABASE exceptiondesk TO exceptiondesk_ai_app;
\c exceptiondesk
CREATE SCHEMA ai AUTHORIZATION exceptiondesk_ai_app;
REVOKE ALL ON SCHEMA ai FROM PUBLIC;
REVOKE ALL ON SCHEMA business FROM exceptiondesk_ai_app;
SELECT has_schema_privilege('exceptiondesk_ai_app','business','USAGE') AS ai_can_read_business_schema,
       has_schema_privilege('exceptiondesk_app','ai','USAGE') AS backend_can_read_ai_schema;
```
Both booleans should be false (if they are true, stop and review grants, including PUBLIC and inherited roles). Do not drop any database/schema or recreate existing roles. If role or schema exists, verify ownership and privilege and reuse it. With pgAdmin, create a Login/Group Role with the above restrictions using the UI and set the password in Definition. Run GRANT/CREATE SCHEMA/REVOKE/SELECT in Query Tool connected to exceptiondesk, excluding psql backslash commands. The AI role owns ai so it can perform explicit local migrations. Production can separate runtime and migration privileges later.

## 3. Configure the local .env

In ai-service:
```powershell
if (-not (Test-Path .env)) { Copy-Item .env.example .env }
python -c "import secrets; print(secrets.token_urlsafe(48))"
```
Generate the internal service secret locally, do not paste into chat. Edit ai-service/.env (not just the repository root .env):
```dotenv
AI_DB_HOST=localhost
AI_DB_PORT=5432
AI_DB_NAME=exceptiondesk
AI_DB_USER=exceptiondesk_ai_app
AI_DB_PASSWORD="your actual AI database role password"
INTERNAL_SERVICE_SECRET="your generated random secret"
GROQ_API_KEY="your actual Groq key"
GROQ_MODEL=openai/gpt-oss-20b
```
No quotes needed for simple values, but use proper dotenv quoting for special characters. Only placeholder text in this guide: fill privately. Process environment overrides .env, so avoid stale env vars. Restart FastAPI after editing. The root .env is not loaded automatically by this service.

## 4. Apply migration and seed synthetic policies
```powershell
python -m app.migrate
python -m app.migrate
python -m app.seed_policies
python -m app.seed_policies
```
First migrate creates ai.schema_migrations, ai.policy_documents and ai.policy_chunks; second is a no-op. First seed downloads BAAI/bge-small-en-v1.5 to Hugging Face cache if not already present (CPU inference; internet/disk needed for first model load), embeds Markdown passages and stores them in PostgreSQL. Second seed returns unchanged, without recomputing embeddings. Four document versions should exist with multiple chunks in total. Do not reset or overwrite existing policies. If a policy has changed, create version 2 rather than change v1 in place.

Optional pgAdmin verification (administrator, exceptiondesk):
```sql
SELECT code, version, embedding_model FROM ai.policy_documents ORDER BY code;
SELECT count(*) AS chunks, min(jsonb_array_length(embedding)) AS min_dimensions,
       max(jsonb_array_length(embedding)) AS max_dimensions
FROM ai.policy_chunks;
SELECT name FROM ai.schema_migrations;
```
Dimensions must be 384; no business data is modified.

## 5. Start AI service and test

```powershell
python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```
GET http://localhost:8000/health remains public and returns the original liveness response; it is not a database or Groq readiness check. Swagger URL http://localhost:8000/docs.

For every /internal/v1 request use Postman header X-Internal-Service-Secret set to your generated secret; use a private local environment variable, never export it in a shared collection. Content-Type application/json for JSON bodies.

- GET /internal/v1/policies — 200 list of four demo documents in clean database (more if you ingested additional documents).
- POST /internal/v1/policies/retrieve — 200 with category-specific and GENERAL chunks from latest versions. Body:
```json
{"query":"Shipment is past the promised delivery date and still in transit. What evidence should be checked?","category":"DELAYED_SHIPMENT","top_k":3}
```
Expect nonempty results: policy_code, policy_version, chunk_id, exact text, cosine_score, bm25_score, rrf_score. Check that the delayed shipment policy appears and general policy is permitted; unrelated categories excluded. Model numerical ranks can vary.
- POST /internal/v1/llm/check — no body; 200 provider=groq, configured model and result.status=ok. Real request, consumes one call from your account. Check Groq console quota and do not enable paid fallback. 429 means rate limited; 502 provider/configuration or validation failure; 503 missing config; 504 timeout. No automatic retries, no silent mock response.
- Repeat retrieval without secret — 401. Test POST /internal/v1/policies with body below only if you want an extra policy version; use synthetic text:
```json
{"code":"DEMO_TEST","version":1,"title":"Synthetic test","category":"GENERAL","content":"Always document evidence before making a recommendation."}
```
First 201, identical retry 200, changed content with same version 409. Latest version only retrieved; old chunks remain for citations. No public delete or mutation of existing versions.

## 6. Commit after local gate
From repo root, check staged file names and ensure .env and .desk are not tracked:
```powershell
git status --short
git diff --check
git add .
git diff --cached --stat
git commit -m "feat: add Groq structured inference and policy hybrid retrieval"
git push -u origin feature/day05-ai-foundation
```

## Authoring verification / limitations
22 added unittest cases passed in authoring environment using HTTPX transport and in-memory repository/embedding test doubles, and the original health assertion passed separately. Python compileall passed. This workspace has no live PostgreSQL server, psycopg or sentence-transformers package/model and no Groq credentials. Real SQL migration, actual BGE embeddings, retrieval on persisted data, user's pytest and live Groq check are required locally. A Starlette HTTPX deprecation warning appeared in this workspace. Actual Groq structured schema support for gpt-oss-20b checked against official documentation (https://console.groq.com/docs/structured-outputs and https://console.groq.com/docs/api-reference); live model availability/quota is account-specific. No automatic price/plan switch.
Exact retrieval capped at 2000 candidate chunks; no vector index. BGE truncates unusually token-dense passages beyond model limits; chunks are character-based and not token-aware. RRF returns ranked candidates, not guaranteed relevant passages; Day 6 must validate grounding and abstain when evidence is insufficient. No user administration/Java policy routes, no agent orchestration or production case integration yet.
