# API contract — Day 4

## Implemented endpoints
All Java routes default to denied unless explicitly authorized. Bearer JWT goes in Authorization header, not cookies. JSON bodies use Content-Type: application/json.

| Method & path | Access | Success |
|---|---|---|
| GET /api/health | Public | 200 text: ExceptionDesk backend is running |
| POST /api/auth/login | Public | 200 JSON; valid active account credentials only |
| GET /api/auth/me | ADMIN, ANALYST, MANAGER | 200 UserResponse for signed subject |
| GET /api/admin/users | ADMIN only | 200 array of UserResponse, sorted by email |
| GET /v3/api-docs | Public if enabled | OpenAPI JSON |
| GET /swagger-ui/index.html | Public if enabled | Swagger UI |
| GET /health (FastAPI, port 8000) | Public | 200 JSON status/service |

### Login
Request: {"email":"admin@exceptiondesk.local","password":"<locally configured password>"}
Response shape:
```json
{"accessToken":"<signed JWT>","tokenType":"Bearer","expiresIn":3600,"user":{"id":"<uuid>","email":"admin@exceptiondesk.local","role":"ADMIN","active":true,"createdAt":"2026-12-18T00:00:00Z"}}
```
Email trimmed and lowercased; max 254 characters, validated email. Password nonblank and at most 72 UTF-8 bytes (BCrypt). Invalid login returns same 401 for unknown email, wrong password or disabled user. Cache-Control: no-store on successful login. No registration endpoint. Account provisioning is via an opt-in startup runner; admin mutation endpoints come later.

UserResponse: id UUID, email string, role enum ADMIN/ANALYST/MANAGER, active boolean, createdAt UTC instant. No password hash.

Access token: HS256, issuer exceptiondesk, audience exceptiondesk-api, subject canonical user UUID, iat and required exp (one hour), role, token_use=access. Signature, issuer, audience, timestamps and claim shape checked. Current user's active status and role are checked in PostgreSQL on each authorized request. Role claim maps to ROLE_* authority. Internal investigation credentials will use a different audience/purpose and are not accepted as access tokens.

### Errors
RFC 9457-style ProblemDetail JSON: type, title, status, detail, instance; validation errors may include errors[{field,message}]. 400 invalid request; 401 missing, invalid, expired token or login credentials; 403 authenticated but forbidden; 409 integrity conflict; 500 unexpected server error (generic message, no internal stacktrace). Browser CORS rejection uses Spring's own CORS response before application handlers. Unknown routes are deny-by-default, so unauthorized callers may see 401/403 rather than 404.

### Planned (not implemented)
GET/POST /api/policies; POST /internal/v1/investigations (AI); case-scoped read-only internal Java tools. Mutations use idempotency keys where relevant. Role and resource authorization enforce workflow; ADMIN does not inherit MANAGER permission.

## Day 3 business APIs

| Method & path | Access | Success |
|---|---|---|
| GET /api/orders?page=0&size=20 | All three roles, shared synthetic internal catalog | 200 PageResponse<OrderSummary> |
| GET /api/orders/{id} | All three roles | 200 OrderDetail |
| GET /api/cases?page=0&size=20 | Admin/manager all; analyst creator or assignee only | 200 PageResponse<CaseResponse> |
| GET /api/cases/{id} | Same resource visibility | 200 CaseResponse |
| POST /api/cases | ANALYST only | 201 CaseResponse with Location header |

PageResponse: items[], page (zero-based), size (1–100), totalElements, totalPages. Stable newest-first lists with ID tie-breaker.

OrderSummary: id UUID, orderNumber, customerReference (synthetic ID), status PLACED/SHIPPED/DELIVERED/CANCELLED, currency, placedAt. OrderDetail: order (OrderSummary), items[] (id, sku, productName, quantity, unitPrice), shipments[] (id, trackingNumber, carrier, status, expectedDeliveryAt, deliveredAt nullable, deliveryEvidence nullable, events[]), totalAmount (sum of unitPrice times quantity; excludes shipping/tax). Shipment statuses/events PENDING/IN_TRANSIT/DELIVERED/EXCEPTION. Events include id, eventType, description, occurredAt (UTC).

CreateCaseRequest: orderId UUID, category DELAYED_SHIPMENT / DELIVERED_NOT_RECEIVED / INCORRECT_OR_DAMAGED_PRODUCT, description nonblank max 2000 characters. Actor from verified JWT; status always OPEN, assignedTo null. No user-supplied assignment or state. Response includes id, orderId, category, description, status, createdBy, assignedTo, createdAt, updatedAt, version.

400 invalid request (including invalid pagination); 401 anonymous/invalid JWT; 403 role not allowed to create; 404 missing order or absent/inaccessible case. Analyst case details use 404 when not creator/assignee to avoid case ID enumeration. Admin has no manager/analyst workflow mutation access. 409 DB constraint conflict. No unrestricted updates or deletes. Day 4 workflow routes below; POST case now requires Idempotency-Key.

Enable opt-in demo orders via DEMO_BUSINESS_DATA_ENABLED=true; no automatic cases. Other roles cannot modify order data through these APIs.

## Workflow (Day 4 routes, real AI since Day 7)
Every case-mutating POST including create requires Idempotency-Key (1–128 ASCII letters, digits, dot, underscore, colon, hyphen). Actor+key unique. Different request with same key -> 409, same successful request replays response after current actor authorization. All workflow mutations below require nonnegative expectedVersion. A stale expectedVersion or optimistic write conflict returns 409. No general status PATCH.

| Method/path | Actor | Body fields | Response |
|---|---|---|---|
| GET /api/assignees | MANAGER | page,size query | 200 active analyst UserResponse page |
| POST /api/cases/{id}/assign | MANAGER | analystId,expectedVersion | 200 CaseResponse |
| POST /api/cases/{id}/investigate | Assigned ANALYST | expectedVersion | 200 WorkflowResult |
| POST /api/cases/{id}/submit | Assigned ANALYST | investigationId,expectedVersion | 200 WorkflowResult |
| POST /api/cases/{id}/approve | MANAGER | investigationId,expectedVersion,reason | 200 WorkflowResult |
| POST /api/cases/{id}/reject | MANAGER | investigationId,expectedVersion,reason | 200 WorkflowResult |
| GET /api/cases/{id}/investigations | Same case visibility as Day 3 | page,size | 200 PageResponse newest attempt first |
| GET /api/cases/{id}/audit | Same case visibility as Day 3 | page,size | 200 PageResponse chronological audit ID |

WorkflowResult: caseData (CaseResponse), investigation (id,caseId,attempt,requestedBy,provider,status,evidence,recommendation,errorCode,startedAt,finishedAt,approval). Approval nullable; contains id,investigationId,decidedBy,decision,reason,decidedAt. Reason nonblank <=1000. Persisted FAILED investigation is 200 with caseData.status INVESTIGATION_FAILED and errorCode. Day 7 uses real FastAPI by default; missing internal-service configuration -> 503 before attempt. Legacy regression fixture requires workflow-fixture profile plus explicit mock flag and is never an automatic fallback. Approve resolves internal case only; no real refund or replacement.

Status rules: OPEN/REJECTED/INVESTIGATION_FAILED may be assigned or investigated; investigation requires assigned analyst. INVESTIGATING -> RECOMMENDATION_READY or INVESTIGATION_FAILED. RECOMMENDATION_READY -> PENDING_APPROVAL via latest successful investigation. Manager PENDING_APPROVAL -> RESOLVED or REJECTED, records decision on that investigation. Rejected requires new attempt before resubmission. All case list/resource rules retained. ADMIN has review but no workflow writes. Related audit, case changes, idempotency result and investigation/decision changes commit together in Day 4 local mock. Missing/invalid header or input, inactive/non-analyst assignment -> 400. Visible-but-unassigned analyst writing -> 403; absent or inaccessible case -> 404. Original successful replay can have an older version; GET current case before next operation.

## Day 5 — internal AI APIs (FastAPI port 8000)
GET /health unchanged, public liveness. All /internal/v1 endpoints require X-Internal-Service-Secret matching configured secret (minimum 32 bytes). No public policy endpoints yet.
| Method/path | Request | Response |
|---|---|---|
| POST /internal/v1/policies | code, version, title, category, content | 201 PolicySummary (200 duplicate, 409 conflicting version) |
| GET /internal/v1/policies | page,size | 200 list of PolicySummary (all versions) |
| POST /internal/v1/policies/retrieve | query, optional category, top_k (1–10) | 200 query,candidate_count,results |
| POST /internal/v1/llm/check | no body | 200 provider,model,result.status=ok |
PolicySummary: id,code,version,title,category,content_sha256,chunk_count,embedding_model,created_at. Category GENERAL or one of three business categories. Retrieval results include chunk_id,policy_id,policy_code,policy_version,title,category,chunk_index,text,cosine_score,bm25_score,rrf_score,dense_rank,lexical_rank. Only latest version per code; category filter includes GENERAL. Exact-search cap 2000; empty corpus returns empty results. No LLM call for retrieval. 401 invalid secret, 422 validation, 429 provider quota, 502 provider errors/invalid responses, 503 absent configuration/database/model/unavailable corpus, 504 provider timeout. LLM check consumes a real Groq call, never uses runtime mock. Day 7 exposes authorized Java policy operations and case orchestration.

## Day 6 — internal investigation (FastAPI)
POST /internal/v1/investigations requires existing X-Internal-Service-Secret. Body investigation_id,case_id,order_id (UUID), category (one of three case categories), description, snapshot (existing Java OrderDetail shape: order,items,shipments,totalAmount, camelCase nested fields). Snapshot.order.id must match order_id; bounded lists and unique item/shipment/event IDs. Input is supplied by trusted local caller only in Day 6, not verified against Java. 200 InvestigationResult: investigation_id,case_id,order_id,category,provider,model,classification,evidence,policies,recommendation,guardrail_reasons,trace,llm_calls,requires_human_approval=true. Evidence includes source UUID, evidence_id, executed read-only tools, findings, missing information, blockers and supporting evidence groups. Rec contains action,summary,rationale,evidence_ids,policy_chunk_ids,missing_information,source=GROQ or GUARDRAIL. Allowed category action: CHECK_CARRIER_STATUS/REQUEST_CARRIER_INVESTIGATION/REQUEST_PRODUCT_EVIDENCE respectively, or MANUAL_REVIEW. No execution. Four trace stages with timings and call counts. One call if guardrail precludes final call; normal two; invalid references -> GUARDRAIL manual review, not provider failure. 401 auth, 422 invalid payload/scope mismatch, 429/502/503/504 dependencies. No idempotency or persistence in FastAPI orchestration; user-visible actual Java endpoint unchanged until Day 7.


## Day 7 — integrated investigation
Public route unchanged: POST /api/cases/{id}/investigate with assigned analyst JWT, Idempotency-Key and {"expectedVersion": number}. Spring derives all internal IDs, declared category and minimized OrderDetail from the locked case and business database. No caller-supplied snapshot, no generic tool endpoint, no AI access to business schema. The internal API stays protected by the existing shared secret; Java validates scope, citations, coherent source groups, actions, approval flag and trace before committing.
- Result remains HTTP 200 WorkflowResult. Persisted provider GROQ. Successful AI recommendation (including MANUAL_REVIEW) -> RECOMMENDATION_READY; failures -> INVESTIGATION_FAILED and fixed errorCode (e.g. AI_RATE_LIMITED, AI_TIMEOUT, AI_UNAVAILABLE, AI_RESPONSE_INVALID, AI_ATTEMPT_EXPIRED). Missing configuration before start -> 503.
- evidence includes original facts/executed_tools/findings/supporting_groups plus snapshot_origin=SPRING_AUTHORIZED_ORDER, model, classification, policies, guardrail_reasons, trace, llm_calls, requires_human_approval, order_id/category. recommendation includes action, summary, deterministic rationale, refs, missing information, source.
- In-progress same key -> 409. Terminal same key + same body -> exact stored response (even failed). Different payload/operation -> 409. New attempt requires fresh key, current version and eligible case. Lease recovery and no automatic external retries. Local historical mock attempts retain LOCAL_WORKFLOW_MOCK.
