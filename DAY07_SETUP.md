# Day 7 — Spring Boot + real FastAPI integration (2026-12-23)

Baseline: user's uploaded backend/src archive, matching the saved Day 6 sources except Windows line endings. Day 6 live normal, guardrail and unauthenticated checks reported by user; the pasted 422 was malformed UUID rather than valid mismatched scope. Day 6 Python mismatch unit test already covers actual scope. No additional sources required. This is a root-relative patch, not a full Git repository. Your existing local credentials, Maven wrapper, pom.xml, Python venv, frontend and AI database remain in place.

## 1. Apply the patch (Windows PowerShell)
Stop both servers. From the ExceptionDesk root, first confirm Day 6 is committed/merged and the working tree is clean. Do not discard unrelated local changes.

~~~powershell
git status --short
git branch --show-current
git log -1 --oneline
git switch main
git switch -c feature/day07-integration
~~~

The patch moves Java packages. BEFORE extracting, remove ONLY these tracked obsolete paths:
~~~powershell
git rm -r backend/src/main/java/com/exceptiondesk/backend/domain
git rm backend/src/main/java/com/exceptiondesk/backend/HealthController.java
git rm backend/src/main/java/com/exceptiondesk/backend/entity/UserRole.java
~~~

Extract the Day 7 zip directly into the repository root and replace matching files. Do not extract into backend or a nested ExceptionDesk folder. The zip contains complete backend/src plus changed Python/docs; V1–V3 are byte-identical to your uploaded source. V4 is a new Flyway migration. No pom or requirements changes and no Python SQL migration.

Check:
~~~powershell
Test-Path backend/src/main/java/com/exceptiondesk/backend/domain
git status --short
~~~
First should be False. If there are uncommitted edits to old paths, preserve them before running git rm; no force deletes.

## 2. Core flow
1. Analyst JWT + role + assignment authorize case. Case ID in path; client body only expectedVersion and Idempotency-Key header. Server chooses case/order/attempt IDs, category and snapshot.
2. Transaction one locks case row, checks version/state, reserves actor/key+request hash, reads authoritative order through existing BusinessService, saves RUNNING attempt, sets INVESTIGATING, writes audit and commits.
3. Java sends bounded, minimized snapshot to FastAPI using shared internal service secret. No database transaction or open locks during Groq. Tool access is an allowlisted Python read-only view of this one snapshot. No new generic internal order endpoints, no direct AI access to business schema, no model-controlled SQL or arbitrary IDs. Customer reference, tracking, carrier text, event descriptions, raw delivery proof omitted; complaint/product/order facts still reach hosted Groq, so use synthetic records only.
4. Spring validates response attempt/case/order/category, allowed action, approval flag, fact source IDs against snapshot, category-specific policy references, supporting shipment group, stage timing/call count. Python validates model output first. Model chooses action/citations; deterministic findings now supply user-facing rationale instead of unverified date statements from model.
5. Transaction two locks case, verifies active attempt, updates success/failure, persists trace/policies/classification/evidence/recommendation in existing JSONB, audit and finalized idempotency response atomically.
6. Same actor/key + identical body returns original persisted outcome; in-flight 409. Changed operation/payload on same key 409. Timeout/remote auth/rate limit/invalid response recorded as FAILED (HTTP 200 WorkflowResult by Day 4 convention; inspect caseData.status). Same key never starts another attempt. Refresh case then use new key/version to retry deliberately. No automatic Groq retry or fallback.
7. Lease = configured timeout + 30 seconds; scheduled sweep every 30 seconds recovers expired RUNNING attempts to INVESTIGATION_FAILED/AI_ATTEMPT_EXPIRED. Same-key retry can also finalize expired attempt. Late result cannot overwrite recovered terminal result. External inference might have continued after client timeout; this prevents duplicate local attempts on the same key, not exactly-once external delivery. No new distributed queue; synchronous caller with durable local lifecycle.
8. Submit latest successful recommendation; manager approval remains mandatory. Approve only changes internal case status, never executes carrier/refund/replacement. Legacy Day 4 fixture is only active with both workflow-fixture Spring profile and mock flag; production defaults real Groq, no fallback.

## 3. Rotate the shared service secret (you exposed the previous one in chat)
Generate a new random local secret without printing it. From root:
~~~powershell
$secret = python -c "import secrets; print(secrets.token_urlsafe(48))"
$env:INTERNAL_SERVICE_SECRET = $secret
~~~
Update INTERNAL_SERVICE_SECRET in ai-service/.env to exactly the new value, without posting it. One safe terminal-only method (existing .env must exist):
~~~powershell
$p = Resolve-Path ai-service/.env
$lines = Get-Content $p
$lines = @($lines | Where-Object { $_ -notmatch '^\s*INTERNAL_SERVICE_SECRET\s*=' })
$lines += "INTERNAL_SERVICE_SECRET=$secret"
[IO.File]::WriteAllLines($p.Path, [string[]]$lines, [Text.UTF8Encoding]::new($false))
~~~
This overwrites only the secret entry and normalizes line endings/encoding, preserving other settings. Never commit .env. If the AI service process has an older environment variable, remove it before restart so dotenv reads the new value. Keep this Spring terminal open; process variables are session-scoped. Do not print or share the new secret.

## 4. Automated tests
AI terminal:
~~~powershell
cd ai-service
. .\.desk\Scripts\Activate.ps1
python -m pytest -q
~~~
Expected 39 Python tests (38 Day 6 + 1 regression for incorrect model rationale).

Spring test terminal from root (use separate test PostgreSQL as prior days):
~~~powershell
. .\scripts\day02-env.ps1 -TestOnly
cd backend
.\mvnw.cmd test
~~~
Expected 40 Java tests (34 prior + 6 remote integration). No live Groq dependency for Java tests: local ephemeral HTTP fixture checks actual Java HTTP client, internal header, real test DB and transaction behavior. Legacy mock tests explicitly activate workflow-fixture; real app must not activate it. Check V4 applied to test DB. Do not set TEST_DB_URL to the production database.
Authoring environment: all main Java sources except unchanged OpenApiConfig compiled against saved exact-version runtime dependency jars. Actual cross-language HTTP smoke (Python generated response shapes using test-only transport, actual Java client) passed 56 assertions across all 3 categories and guardrail case. Python 38 unittest tests plus original health assertion passed. Maven, PostgreSQL test server, Spring test dependencies and live Groq are not available here; actual full Java test execution and Flyway V4 runtime verification are local gates, not claimed passed.

## 5. Start both services
AI terminal:
~~~powershell
cd ai-service
. .\.desk\Scripts\Activate.ps1
Remove-Item Env:INTERNAL_SERVICE_SECRET -ErrorAction SilentlyContinue
python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
~~~
Do not regenerate embeddings; prior Day 5 seed remains. Restart required after secret/code change. Check GET http://127.0.0.1:8000/health.

Spring terminal with generated/re-entered new INTERNAL_SERVICE_SECRET:
~~~powershell
# From repo root; only if DB/JWT/demo environment not already configured:
. .\scripts\day02-env.ps1
$env:AI_SERVICE_URL = 'http://127.0.0.1:8000'
$env:AI_TIMEOUT_SECONDS = '90'
$env:MOCK_INVESTIGATION_ENABLED = 'false'
$env:DEMO_BUSINESS_DATA_ENABLED = 'true'
# INTERNAL_SERVICE_SECRET must already equal the one in ai-service/.env.
cd backend
.\mvnw.cmd spring-boot:run
~~~
Check V4 migration succeeded and GET http://localhost:8080/api/health. Default AI timeout 90s; increase Postman request timeout above 90s if necessary because first BGE query may cold-load. No public AI port.

## 6. Live Postman gate
All external calls use Spring port 8080, not direct FastAPI. Set baseUrl, analyst_token, manager_token, order_id, analyst_id, case_id, version, investigation_id as Postman variables. Use a new Idempotency-Key for each mutation except replay. Do not hardcode secrets in a collection.

1. POST {{baseUrl}}/api/auth/login separately as analyst and manager, with existing demo passwords. Read accessToken and analyst user.id from response. GET /api/orders with analyst token; choose orderNumber ED-DEMO-001 and copy id.
2. POST /api/cases with analyst Bearer token, Content-Type application/json, Idempotency-Key day07-create-<unique>. Body {"orderId":"<order_id>","category":"DELAYED_SHIPMENT","description":"Customer reports that the headset shipment has not arrived past the promised delivery date."}. Expected 201 OPEN; copy id/version.
3. POST /api/cases/{{case_id}}/assign with manager token and new key; body {"analystId":"<analyst_id>","expectedVersion":<current version>}. Expected 200 OPEN assigned; copy new version.
4. POST /api/cases/{{case_id}}/investigate with assigned analyst token, new Idempotency-Key, body {"expectedVersion":<assigned version>}. Expected 200 with caseData.status=RECOMMENDATION_READY, investigation.provider=GROQ/status=SUCCEEDED, evidence.snapshot_origin=SPRING_AUTHORIZED_ORDER, four trace stages, policy IDs, references, requires_human_approval=true; allowed CHECK_CARRIER_STATUS or grounded MANUAL_REVIEW. A guardrail manual review is a successful recommendation, not failure. Copy investigation.id and caseData.version. If HTTP 200 but INVESTIGATION_FAILED, examine errorCode, diagnose and retry after refresh with new key; do not call it passed.
5. Repeat exact same investigate request (original key AND old original body/version). Expected exact replay result/attempt; FastAPI no second request. Change body with same key -> 409.
6. GET /api/cases/{{case_id}}/investigations and /api/cases/{{case_id}}/audit; check retained real trace, policies, evidence and audit. Manager cannot POST investigate (403).
7. Submit using analyst POST /api/cases/{{case_id}}/submit with new key, {"investigationId":"<investigation_id>","expectedVersion":<latest version>}; expect PENDING_APPROVAL. Manager POST /api/cases/{{case_id}}/approve with new key and {"investigationId":"<investigation_id>","expectedVersion":<new version>,"reason":"Reviewed tracking evidence and policy."}; expect RESOLVED, approval APPROVED. No actual carrier operation.
8. Failure and recovery: create/assign a fresh case, stop FastAPI, POST investigate with fresh key/current version. Expect HTTP 200, caseData INVESTIGATION_FAILED, attempt FAILED, errorCode AI_UNAVAILABLE (or AI_TIMEOUT if network stalls), no recommendation. Same key repeats failure, not another attempt. Restart FastAPI; new key + failed case's new version starts attempt 2. Expect success. Restart recovery for expired attempts is covered by Java test; no need to kill DB or edit data manually.
Optional if time: repeat normal flow for ED-DEMO-002 (DELIVERED_NOT_RECEIVED) and ED-DEMO-003 (INCORRECT_OR_DAMAGED_PRODUCT), without performing a real business mutation.

## 7. Commit only after verification
From project root review git status and staged changes, ensure no .env, sbcred.env, .desk, compiled artifacts. 
~~~powershell
git diff --check
git add .
git diff --cached --stat
git commit -m "feat: integrate durable Groq investigations and reorganize backend packages"
git push -u origin feature/day07-integration
git switch main
git merge --ff-only feature/day07-integration
git push origin main
~~~

Day 8 next: minimal React workflow screens. Day 9 failure paths and categories. Day 10 evaluation including retrieval/LLM accuracy and latency. Day 11 Docker/CI. Day 12 deployment/demo/docs. Preserve strict 2026-12-28 deadline.
