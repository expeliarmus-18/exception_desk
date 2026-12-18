# Architecture (planned)
React → Spring Boot → FastAPI → hosted LLM. Spring owns users, order data, case transitions, approvals and audit. FastAPI owns four bounded agent stages and policy retrieval. One PostgreSQL database; separate business and policy ownership. FastAPI has no direct business table access. Case-scoped signed credential plus internal service secret; recheck actor permissions in Java. No open DB transaction across LLM calls.

## Domain
app_users, orders, order_items, shipments, shipment_events, exception_cases, ai_investigations (versioned recommendations/evidence JSONB), approvals, audit_logs, policy_documents, policy_chunks. Case assignee FK; optimistic version; approval references a specific investigation. Retain evidence snapshots and prior decisions.

## State transitions
OPEN → INVESTIGATING → RECOMMENDATION_READY → PENDING_APPROVAL → RESOLVED. INVESTIGATING → INVESTIGATION_FAILED → INVESTIGATING. PENDING_APPROVAL → REJECTED → INVESTIGATING (new recommendation version before resubmission). Manager approves only current pending recommendation. Resolution is simulated, no external financial mutations. Audit and state changes atomic. Recover stale investigations via timeout/recovery operation.
