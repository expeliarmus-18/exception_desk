# API contract
Implemented Day 1: GET /api/health (Java, text), GET /health (AI, JSON status/service).

Planned, not implemented: POST /api/auth/login; GET /api/orders; GET/POST /api/cases; GET /api/cases/{id}; POST /api/cases/{id}/assign, /investigate, /submit, /approve, /reject; GET/POST /api/policies; POST /internal/v1/investigations (AI); case-scoped read-only internal Java tools. Mutations use idempotency keys where relevant. Errors use ProblemDetail. Detailed payloads to be finalized with implementation.
