# Day 8 — React workspace and combined Day 7/8 live verification

Day 7: user confirmed 40 Java + 39 Python tests, all passed. At the user's request, defer standalone Postman checks and verify the integrated live flow in the UI. No Java/Python runtime changes in this patch. Plain React, Vite, CSS, Fetch; no additional runtime dependencies, no mock runtime provider, no FastAPI secrets or Groq key in the browser.

## Apply
Extract the Day 8 ZIP at the project root. Replace matching files. No deletions required. If Day 7 has not yet been committed, keep that branch and commit the combined Day 7/8 work only after live verification (or commit Day 7 automated-tested checkpoint separately). Do not discard local edits or switch branches with uncommitted work.

## Start services (three terminals)
From the root, use the existing verified Day 7 configuration; see DAY07_SETUP.md for secure setup, DB credentials, Flyway V4, and shared-secret rotation. If the previously pasted internal secret has not been rotated, rotate it before running the live flow. Keep the same value on both services; never put it in frontend/.env.

AI terminal:
~~~powershell
cd ai-service
.\.desk\Scripts\Activate.ps1
python -m uvicorn app.main:app --host 127.0.0.1 --port 8000
~~~
Spring terminal, with your existing DB, JWT and INTERNAL_SERVICE_SECRET process environment:
~~~powershell
$env:AI_SERVICE_URL = "http://127.0.0.1:8000"
$env:AI_TIMEOUT_SECONDS = "90"
$env:MOCK_INVESTIGATION_ENABLED = "false"
$env:DEMO_BUSINESS_DATA_ENABLED = "true"
cd backend
.\mvnw.cmd spring-boot:run
~~~
Confirm /api/health and V4 startup. If demo accounts are already seeded, use existing passwords (seeding won't reset). Do not run the workflow-fixture profile.

Frontend terminal from root:
~~~powershell
cd frontend
npm ci
npm test
npm run build
npm run dev
~~~
Open http://localhost:5173. The Vite proxy sends /api requests to Spring Boot port 8080; the browser does not connect to FastAPI or PostgreSQL. For local development keep VITE_API_BASE_URL unset. A separate deployment may set it to the Spring public origin; use same-origin HTTPS reverse proxy in production (Day 11/12). Node compatible with Vite 7.2.2 required (20.19+ or 22.12+). The provided lockfile supports repeatable install.

## Combined live verification — no repeated Postman calls
Use one fresh case on ED-DEMO-001 synthetic order, DELAYED_SHIPMENT, with description "Customer reports the headset shipment has not arrived past the promised date." All IDs, tokens, version numbers, and idempotency keys are handled by the UI.

1. Sign in as analyst with your configured password. Open Orders, choose ED-DEMO-001, inspect items/shipments. Click Create case (or New case from Cases). Choose category and enter description. Expect OPEN, unassigned.
2. Sign out → manager → open the created case → Assign analyst → choose the analyst account. Expect assignment saved.
3. Sign out → analyst → case → Start AI investigation. Wait (first request may cold-load BGE, default Java timeout 90s). Expect RECOMMENDATION_READY / SUCCEEDED and provider GROQ, normal 2 calls or explicit guardrail 1–2, four stages, evidence from SPRING_AUTHORIZED_ORDER, policy citations, recommendation and approval required. If INVESTIGATION_FAILED, do not mark success; examine saved errorCode.
4. Click Verify replay in Workflow actions while still on this same case/session immediately after the investigation. Expect exact cached response, unchanged attempt count. The button uses the stored original key and body; it does not create a new attempt.
5. Submit for approval → confirm. Expect PENDING_APPROVAL. Sign out → manager → open the case → Approve recommendation, enter reason. Expect RESOLVED, approval APPROVED. No real-world order/carrier/refund action executes.
6. Open Investigation history and Audit trail. Confirm attempt and decision persisted, with start/completed/submitted/approved events. Logout → admin → Users and Cases read access, no case mutation controls.
7. Optional next combined Day 9 failure path (not required to spend Groq calls right now): create another case/assign, stop FastAPI, click investigate as analyst; expect INVESTIGATION_FAILED with saved error code. Restart FastAPI; new attempt with fresh key/version. In ambiguous timeout/network failures the UI preserves original key/body in tab session and exposes Retry same request instead of creating duplicate. For manager rejection, reject with reason and verify analyst can start a fresh investigation. Test remaining categories ED-DEMO-002/003 on Day 9.

The prior Java integration tests already cover JWT/role rules, invalid upstream scope, idempotency, concurrency, recovery, retry and approval. The browser tests do not replace those negative tests. Use actual live services for the final gate. Standalone Postman tests are intentionally deferred, not claimed passed.

## Frontend verification and design
- Production-build browser smoke passed against test-only public API HTTP fixtures: all three roles, case creation/assignment, simulated AI outage and recovery, ambiguous retry, exact replay without duplicate attempt, evidence/history/audit, submit/approve, order details, and mobile viewport without horizontal overflow. No browser page errors. This is not a live PostgreSQL/Groq test.
- npm production build and 10 node:test unit cases passed during authoring. Tests cover workflow visibility/payload, HTTP 200 failed outcome, request headers, same-key retry and session storage.
- React app: login from real API, /auth/me server-verified session recheck, role-gated actions, visible case/order pagination, status/search on current page, manager assignment & decisions, analyst investigation/submit, admin account list, persisted trace/citations/history/audit. No fabricated counts: summary cards except total explicitly refer to current page.
- Using sessionStorage for demo tab access token and unresolved mutating request key/body is a pragmatic local MVP tradeoff; no password stored, no localStorage, no internal secret in JavaScript. Logout clears session. Uncertain requests remain scoped to actor for same-user relogin until resolved or tab closes. Server still enforces authorization. Production hardening (XSS protections, HTTPS, token strategy, rate limiting) remains before public launch.
- No automatic POST retry or duplicate request. Explicit replay preserves the same key AND payload. Terminal failure is HTTP 200 workflow result; use caseData.status to distinguish. Manual review may be a successful recommendation.
- In-memory screen navigation, no user-facing URL deep links. Browser reload returns to queue after checking session. Searches filter current page (not across catalog). No policy admin endpoint exists, so no invented policy CRUD screen. No server-push progress: waiting state while investigation executes and refresh for persisted status. No external agent API directly from browser.

## Commit after live gate
From root inspect staged content. Ensure no .env, venv, model cache, node_modules, dist or secrets. Commit package-lock.json.
~~~powershell
git status --short
git diff --check
git add .
git diff --cached --stat
git commit -m "feat: integrate AI case workflow and React operations workspace"
git push -u origin feature/day07-integration
git switch main
git merge --ff-only feature/day07-integration
git push origin main
~~~
Use the actual current feature branch if different; do not merge until verified.
