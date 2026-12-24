# Day 4 — Case workflow (Windows PowerShell)

> Historical setup: Day 7 supersedes the local mock workflow. Use DAY07_SETUP.md for the real AI integration. The Day 4 fixture now requires an explicit test profile.

Prerequisite: Day 3 has passed 23 automated tests and 8 Postman checks, merged cleanly into main. Begin on feature/day04-workflow. This incremental ZIP is based on the saved Day 3 artifact rather than a fresh clone of the user's Git repository; review differences and preserve local changes. Only files in PATCH_MANIFEST.md are included. No new Maven dependencies and no new database/schema/user setup.

## Apply and test

Stop Spring Boot. Extract the ZIP into the ExceptionDesk repository root (allow the listed file replacements). Then from the root:

```powershell
git branch --show-current
git status --short
. .\scripts\day02-env.ps1 -TestOnly
cd backend
.\mvnw.cmd clean test
```

Use the existing test DB user password. Expected: 34 passing tests (23 existing + 11 workflow checks), no failures/errors. Flyway V3 adds ai_investigations, approvals, audit_logs, idempotency_records and backfills a single creation fact per existing Day 3 case. V1 and V2 unchanged. Test context enables the local simulator irrespective of the development flag; most tests rollback their own writes. The concurrency test uses actual separate committed transactions and deletes only its generated case/audit/idempotency rows in finally. Existing integration suites use the same separate test DB guard. Run serially (Maven default), not in parallel test forks.

Authoring checks: all main Java sources except untouched OpenApiConfig compiled against the Java 21 compiler module and Spring Boot 3.5.16/Spring Security 6.5.11 dependencies in the existing source artifacts. A standalone smoke harness passed 19 assertions for state transitions, forbidden transitions, mock success/failure, evidence and DTO JSON roundtrip. Maven, PostgreSQL and Spring Test/JUnit dependencies are not available here, so the real suite and Flyway SQL have not been executed here. Local gate is mandatory.

## Start development server

From repo root:
```powershell
. .\scripts\day02-env.ps1
$env:DEMO_BUSINESS_DATA_ENABLED = 'true'
$env:MOCK_INVESTIGATION_ENABLED = 'true'
cd backend
.\mvnw.cmd spring-boot:run
```

Use existing credentials. The mock flag is OFF by default; the endpoint returns 503 when a new investigation is requested without the flag. This simulator never calls a hosted LLM, RAG system, external service or payment/shipping system. It creates a marked local recommendation and actual synthetic order snapshot. Approval resolves the internal case only, not a real refund or replacement.

## Quick Postman workflow

Base URL http://localhost:8080. Login as analyst and manager via existing login endpoint; store their respective Bearer tokens. Every POST to /api/cases and case action endpoints requires Content-Type: application/json and an Idempotency-Key header (one new random UUID per intended operation). Login does not need an idempotency key. When intentionally replaying a successful request, reuse the exact same key, route and body. Keys scoped to actor across all mutation routes. Reusing a key for a different payload/operation -> 409. Missing/invalid key -> 400. The original successful JSON response and HTTP status/Location behavior are replayed; current authorization is still checked first. Replay may return an older case version if workflow progressed: fetch current GET case before another operation.

1. ANALYST GET /api/orders, copy UUID of ED-DEMO-001. POST /api/cases with header key (e.g. a newly generated UUID) and body:
```json
{"orderId":"<order UUID>","category":"DELAYED_SHIPMENT","description":"Customer reports a late shipment."}
```
201, OPEN, version 0. Copy case UUID and latest version. Existing Day 3 cases can also be used (GET current version); V3 backfill creates a creation event for them.

2. MANAGER GET /api/assignees (200 paginated active analysts). Copy the analyst's id, NOT manager id. POST /api/cases/{id}/assign:
```json
{"analystId":"<analyst UUID>","expectedVersion":0}
```
200, OPEN, assignedTo equals analyst; version increases. Use a new key for assignment.

3. Assigned ANALYST POST /api/cases/{id}/investigate:
```json
{"expectedVersion":1}
```
200, response caseData.status RECOMMENDATION_READY, investigation.status SUCCEEDED, investigation.provider LOCAL_WORKFLOW_MOCK. Save the investigation UUID and caseData.version from the response. Do not assume exact version increments (start and finish flush separately). If essential order items are absent, this local simulator records FAILED and case becomes INVESTIGATION_FAILED; failure is a persisted 200 result, not a 500. The same assigned analyst can retry with a new key and current version.

4. Assigned ANALYST POST /api/cases/{id}/submit:
```json
{"investigationId":"<investigation UUID>","expectedVersion":3}
```
Use the real latest version from step 3. 200, caseData.status PENDING_APPROVAL.

5. MANAGER POST /api/cases/{id}/approve (or /reject):
```json
{"investigationId":"<investigation UUID>","expectedVersion":4,"reason":"Reviewed the simulated recommendation and evidence."}
```
Use actual latest version from step 4. 200, RESOLVED (or REJECTED); investigation.approval.decision APPROVED (or REJECTED), reason and decidedBy. On rejection the assigned analyst may investigate again with a fresh key and latest version, preserving previous attempts and decisions. Submit and approve only the latest successful investigation; an older revision always returns 409. No real business action occurs.

6. GET /api/cases/{id}/audit?page=0&size=20: 200, chronological by audit ID. Happy path has six events: CASE_CREATED, CASE_ASSIGNED, INVESTIGATION_STARTED, INVESTIGATION_COMPLETED, RECOMMENDATION_SUBMITTED, APPROVAL_GRANTED.
GET /api/cases/{id}/investigations: 200, newest version first, evidence, recommendations and optional human decision.

7. Replay approval request (same token role, same key, EXACT body): 200 with unchanged decision; GET audit still shows one approval event. New key with old expectedVersion -> 409. ADMIN or ANALYST attempting approve -> 403. Unassigned creator attempting investigation -> 403; unrelated analyst reading case, investigations or audit -> 404.

8. Commit only after passing test suite and manual flow:
```powershell
cd ..
git status --short
git diff --check
git add .
git diff --cached --stat
git commit -m "feat: implement case workflow approvals audit and idempotency"
git push -u origin feature/day04-workflow
```
Review credential safety. After verified merge into main, branch Day 5.

## Concepts and engineering boundaries

- State machine: operations know allowed source status. No arbitrary status update endpoint.
- Assignment by MANAGER to active ANALYST, only OPEN/REJECTED/INVESTIGATION_FAILED (no changes during pending approval/closed state). Creator can read case but cannot mutate workflow unless assigned. ADMIN has read access but no manager/analyst mutation privilege.
- Optimistic locking: client supplies expectedVersion, plus Hibernate @Version versioned updates. Case saveAndFlush occurs before new attempt/decision rows, so concurrent independent mutations cannot both succeed. Optimistic conflict -> 409 and full rollback.
- Idempotency: actor + key unique DB index and request SHA-256. A single PostgreSQL transaction reserves key, mutates case, appends audit, saves successful response. Failed operations roll back key reservation. Concurrent same-key requests wait for the winner. New operation = new key; do not use keys as secrets. Keys/results currently retained indefinitely for bounded local MVP; production needs retention/privacy policy.
- Audit is append-only at application level (there is no mutation endpoint). Database runtime owner still has UPDATE/DELETE privileges; storage is not tamper-proof. V3 only backfills known creation, not invented history.
- PostgreSQL structured JSONB captures order/complaint snapshot and mock recommendation; investigation attempts and separate human decisions are retained. JDBC is used for exact SQL conflict handling and JSONB/audit operations, alongside JPA case entities within one Spring transaction.
- Local simulator starts and completes in one short transaction because there is no external call. INVESTIGATING is visible in audit but not as a durable in-flight state. Day 7 MUST split durable start + external HTTP outside transactions + guarded finalize, add timeout recovery and revalidate scope. No LLM calls, RAG or real resolution yet. Day 7 must also adapt idempotency semantics for in-progress requests.
- Do not change migrations V1/V2/V3 after applying them; add new migration if future changes are needed.
