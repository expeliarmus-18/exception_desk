# Day 6 — Multi-agent patch

Baseline: Day 5 verified by user. Root-relative overlay. Preserve actual .env and local edits. No deletions, dependencies, database migrations or Java source changes.

## Added
- `DAY06_SETUP.md`
- `ai-service/app/agents/__init__.py`
- `ai-service/app/agents/classification.py`
- `ai-service/app/agents/investigation.py`
- `ai-service/app/agents/orchestrator.py`
- `ai-service/app/agents/policy.py`
- `ai-service/app/agents/resolution.py`
- `ai-service/app/agents/schemas.py`
- `ai-service/app/api/routes/investigations.py`
- `ai-service/examples/day06_delayed_shipment.json`
- `ai-service/examples/day06_delivered_not_received.json`
- `ai-service/examples/day06_incorrect_or_damaged_product.json`
- `ai-service/tests/test_agents.py`

## Modified
- `API_CONTRACT.md`
- `ARCHITECTURE.md`
- `DECISIONS.md`
- `HANDOFF.md`
- `PATCH_MANIFEST.md`
- `PROJECT_STATE.md`
- `README.md`
- `ai-service/app/main.py`

No actual credentials or generated/cache files. Day 6 synthetic snapshot only; Day 7 integrates the Java authorization boundary and durable workflow. See DAY06_SETUP.md.
