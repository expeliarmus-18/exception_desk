# Day 5 patch — Groq and Policy RAG

Baseline: verified Day 4 artifact plus existing Day 1 AI scaffold; user reports local tests/manual passed. Root-relative overlay; preserve actual .env and user edits. No deletions or Java migrations/source changes.

## Added
- `DAY05_SETUP.md`
- `ai-service/.env.example`
- `ai-service/app/api/routes/llm.py`
- `ai-service/app/api/routes/policies.py`
- `ai-service/app/config.py`
- `ai-service/app/db.py`
- `ai-service/app/errors.py`
- `ai-service/app/llm/__init__.py`
- `ai-service/app/llm/groq.py`
- `ai-service/app/migrate.py`
- `ai-service/app/rag/__init__.py`
- `ai-service/app/rag/chunking.py`
- `ai-service/app/rag/embeddings.py`
- `ai-service/app/rag/repository.py`
- `ai-service/app/rag/retrieval.py`
- `ai-service/app/rag/schemas.py`
- `ai-service/app/rag/service.py`
- `ai-service/app/security.py`
- `ai-service/app/seed_policies.py`
- `ai-service/policies/DELAYED_SHIPMENT.md`
- `ai-service/policies/DELIVERED_NOT_RECEIVED.md`
- `ai-service/policies/GENERAL.md`
- `ai-service/policies/INCORRECT_OR_DAMAGED_PRODUCT.md`
- `ai-service/sql/001_policy_store.sql`
- `ai-service/tests/test_internal_api.py`
- `ai-service/tests/test_policy_api.py`
- `ai-service/tests/test_provider.py`
- `ai-service/tests/test_rag.py`

## Modified
- `.env.example`
- `.gitignore`
- `API_CONTRACT.md`
- `ARCHITECTURE.md`
- `DECISIONS.md`
- `HANDOFF.md`
- `PATCH_MANIFEST.md`
- `PROJECT_STATE.md`
- `README.md`
- `ai-service/app/main.py`
- `ai-service/requirements.txt`

No actual credentials, env folders, model caches or compiled artifacts. See DAY05_SETUP.md for local database role/schema, migration, seed, tests and live verification. User-selected real Groq only (test doubles only in tests).
