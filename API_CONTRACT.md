# API contract — Day 2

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
GET /api/orders; GET/POST /api/cases; GET /api/cases/{id}; POST /api/cases/{id}/assign, /investigate, /submit, /approve, /reject; GET/POST /api/policies; POST /internal/v1/investigations (AI); case-scoped read-only internal Java tools. Mutations use idempotency keys where relevant. Role and resource authorization enforce workflow; ADMIN does not inherit MANAGER permission.
