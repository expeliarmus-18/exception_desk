# Day 6 — Bounded four-agent orchestration

Day 5 verified by user: 23 Python tests, PostgreSQL migration/8 chunks, BGE embeddings, live Groq check and internal-auth rejection. Branch feature/day06-agents from verified Day 5. This patch is based on saved Day 5 sources, not a new clone of the user's local Git repository. Apply root-relative archive after reviewing PATCH_MANIFEST.md; preserve local .env and other changes.

## What we are building

ClassificationAgent: one real Groq structured call, reports inferred category, summary and a list of enum tool names. Does not change stored case category. No model-supplied record IDs or arbitrary tool arguments.

OrderInvestigationAgent: executes the chosen allowlisted read-only tools against exactly one supplied OrderDetail snapshot, adding mandatory tools for the declared category. Checks overdue shipment, delivered tracking event/proof, order items and contradictions; customer complaint is an unverified claim. Evidence references E1, E2 etc link each fact to a source UUID and tool. A non-manual recommendation must cite appropriate tool facts and a coherent shipment evidence group. It does not access business PostgreSQL or call Java yet; this is a synthetic internal-only snapshot test, not verified live business data. No LLM call.

PolicyRetrievalAgent: constructs query from declared category + actual findings + missing facts + reported issue, applies category plus GENERAL filter through Day 5 PolicyService, uses exact cosine/BM25/RRF. Returns exact stored policy chunks, document code/version and IDs. No LLM call.

ResolutionAgent: one real Groq structured call unless guardrails require manual review before the call. Only category-specific next-step action or MANUAL_REVIEW. Require citations to retrieved category-specific policy and actual evidence; validate references and coherent group; never execute fulfillment. Invalid refs/action cause deterministic MANUAL_REVIEW. Provider/network/validation failure propagates as 429/502/503/504, never a pretend successful AI response. Normal path 2 calls; insufficient evidence/category mismatch/no policy -> 1 call. No automatic retry, no paid fallback, no runtime mock.

Trace: classification, order_investigation, policy_retrieval, resolution, durations, LLM call count. Returned in JSON only; Day 7 persists with investigation attempt. No changes to Java or either database migration.

## 1. Install/apply/test
Stop FastAPI. Extract ZIP directly into repository root.

```powershell
git branch --show-current
git status --short
cd ai-service
. .\.desk\Scripts\Activate.ps1
python -m pip check
python -m pytest -q
```

Expected 38 tests (23 Day 5 + 15 added). Test-only HTTPX MockTransport simulates upstream HTTP responses to the actual Groq client; retrieval doubles provide deterministic matches. No runtime mock provider or key use. No new dependencies or DB migrations.

Authoring: 37 unittest cases plus original health assertion passed, compileall and three fixture schema validation passed. Pytest executable, actual PostgreSQL/BGE and Groq credentials unavailable in authoring workspace; user local gate remains required.

## 2. Start FastAPI
Use same existing ai-service/.env and seeded policy DB.
```powershell
python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```
Spring Boot does not need to run for Day 6 synthetic verification.

## 3. Real investigation test
Postman:
- POST http://localhost:8000/internal/v1/investigations
- Authorization: No Auth
- headers: Content-Type application/json; X-Internal-Service-Secret = existing local secret
- Body raw JSON: copy exact content of ai-service/examples/day06_delayed_shipment.json.

Uses a fictional case/order/investigation identifier and snapshot, not actual database order. Never send a real customer's data to hosted Groq. Tracking number, customer reference, carrier free text and delivery-proof content aren't sent to Groq; case description and product/order facts and retrieved policy text are sent. No mutation or DB persistence occurs. Day 6 requires a local trusted caller; the shared-secret check does not authenticate an individual analyst or authorize arbitrary production snapshots.

Expected HTTP 200: provider=groq, category=DELAYED_SHIPMENT, four trace entries, llm_calls=2 in normal path, evidence.snapshot_source=SUPPLIED_SNAPSHOT, recommendation.action=CHECK_CARRIER_STATUS or grounded MANUAL_REVIEW, requires_human_approval=true. Verify policy_chunk_ids actually appear in policies[] and evidence_ids actually appear in evidence.facts[]. The model may choose manual review or trigger an explicit guardrail (not test failure if grounded and permitted), inspect guardrail_reasons. 429 means your account quota, wait for reset; 502/504 report provider failure, do not fake success. No more than two Groq calls per invocation; repeated requests are separate tests, not idempotent yet. A fixed fixture ID in this endpoint is correlation only. Actual Java case mutations and idempotency remain unchanged.

## 4. Insufficient evidence test
Copy the same fixture and replace the shipment events array with an empty array:
```json
"events": []
```
Keep all other fields unchanged. POST with the same header. Expected 200, recommendation.action=MANUAL_REVIEW, recommendation.source=GUARDRAIL, llm_calls=1, guardrail_reasons identifies missing tracking history (and potentially no policy/complete group). This is an explicit deterministic rule; classification still uses real Groq.

## 5. Authorization and input scope
Without secret -> 401 (no Groq call). With valid secret and mismatching top-level order_id vs snapshot.order.id -> 422 (no Groq call).

Optional if quota permits: send examples/day06_delivered_not_received.json and examples/day06_incorrect_or_damaged_product.json. Normal allowed recommendation actions REQUEST_CARRIER_INVESTIGATION and REQUEST_PRODUCT_EVIDENCE (or MANUAL_REVIEW); trace 4 and at most 2 LLM calls each. These categories are already covered in offline tests.

## 6. Commit after test and manual gate
```powershell
cd ..
git status --short
git diff --check
git add .
git diff --cached --stat
git commit -m "feat: orchestrate bounded exception investigation agents"
git push -u origin feature/day06-agents
```
No .env or venv/model caches. Merge Day 6 only after gate; no changes to prior applied migrations.

## Interview refresh
- Agent vs ordinary pipeline: the classifier chooses tools dynamically; code enforces mandatory evidence and scope. Findings change the retrieval query; resolution depends on evidence and policy. Four bounded stages, two model calls; agents 2 and 3 deterministic to save quota, improve consistency and reduce hallucination surface. No autonomous loops.
- Pydantic + structured Groq outputs constrain shapes; semantic validation still required (IDs, action/case scope, cite relevant tools and policy version). Valid references alone don't guarantee factual entailment. Prompt injection mitigated with separated data and instructions, enum actions and guards; not a complete guarantee. Human approval mandatory.
- Snapshot constraints: max 20 items, 5 shipments, 25 events per shipment. Evidence includes latest event per shipment and existence of delivered scan rather than forwarding full free-text event history. No PII/customer data for demo. Exact policy ranking from Day 5, not a confidence measure.
- Model output recommendation is not a business action. Guardrails may return manual review with one call or fall back after two. Service failures propagate. No new Java endpoints, no actual case persistence, no scope-validated Java tools yet; Day 7 connects authorization, external call outside transaction and history/audit.
