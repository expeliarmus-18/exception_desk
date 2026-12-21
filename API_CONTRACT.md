# API contract — Day 3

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
POST /api/cases/{id}/assign, /investigate, /submit, /approve, /reject; GET/POST /api/policies; POST /internal/v1/investigations (AI); case-scoped read-only internal Java tools. Mutations use idempotency keys where relevant. Role and resource authorization enforce workflow; ADMIN does not inherit MANAGER permission.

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

400 invalid request (including invalid pagination); 401 anonymous/invalid JWT; 403 role not allowed to create; 404 missing order or absent/inaccessible case. Analyst case details use 404 when not creator/assignee to avoid case ID enumeration. Admin has no manager/analyst workflow mutation access. 409 DB constraint conflict. No updates, deletes, approvals, assignment or investigation routes yet. POST case retry can duplicate cases until Day 4 idempotency implementation.

Enable opt-in demo orders via DEMO_BUSINESS_DATA_ENABLED=true; no automatic cases. Other roles cannot modify order data through these APIs.
