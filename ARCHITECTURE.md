# Architecture (planned)
React → Spring Boot → FastAPI → hosted LLM. Spring owns users, order data, case transitions, approvals and audit. FastAPI owns four bounded agent stages and policy retrieval. One PostgreSQL database; separate business and policy ownership. FastAPI has no direct business table access. Case-scoped signed credential plus internal service secret; recheck actor permissions in Java. No open DB transaction across LLM calls.

## Domain
app_users, orders, order_items, shipments, shipment_events, exception_cases, ai_investigations (versioned recommendations/evidence JSONB), approvals, audit_logs, policy_documents, policy_chunks. Case assignee FK; optimistic version; approval references a specific investigation. Retain evidence snapshots and prior decisions.

## State transitions
OPEN → INVESTIGATING → RECOMMENDATION_READY → PENDING_APPROVAL → RESOLVED. INVESTIGATING → INVESTIGATION_FAILED → INVESTIGATING. PENDING_APPROVAL → REJECTED → INVESTIGATING (new recommendation version before resubmission). Manager approves only current pending recommendation. Resolution is simulated, no external financial mutations. Audit and state changes atomic. Recover stale investigations via timeout/recovery operation.

## Day 2 — implemented security boundary
Business schema in exceptiondesk PostgreSQL database, owned by dedicated non-superuser exceptiondesk_app. V1 Flyway migration creates business.app_users and records applied migrations in business.flyway_schema_history. Hibernate ddl-auto=validate and open-in-view=false. Separate test DB exceptiondesk_test, separate login exceptiondesk_test_app. Policy schema/role deferred to Day 5.

Request flow: client POST login → validate DTO → lookup normalized user → BCrypt match + active check → Nimbus HS256 signed token. Subsequent request → Spring OAuth2 resource server verifies signature, issuer, audience, expiry and claims → rechecks user's live status/role → converts role to ROLE_* → route rule and method authorization → controller/service. Unknown paths denied. Public health and optional Swagger. No public registration. Seed runner is opt-in, inserts only missing accounts using unique email + ON CONFLICT; never changes role/password of existing accounts. JWT subject is the stable user UUID. DTOs do not expose hashes. Filter and application errors use ProblemDetail except standard CORS handling. CORS explicit origin list; stateless bearer headers rather than cookies; CSRF disabled for this auth model.

Day 3 will use the user UUID for case relationships. Day 4 authorization must independently enforce manager/analyst workflow and case scope. Day 7 service tokens must be distinct in purpose/audience and authorize scope independently.
