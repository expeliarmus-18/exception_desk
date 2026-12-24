# Decisions
- Java 21 and Spring Boot 3.5.16 retained from source POM; resolve dependencies locally before treating as verified. Maven wrapper distribution changed to 3.9.11.
- Python 3.11 isolated environment; Day 1 minimal dependencies, RAG dependencies added on Day 5.
- PostgreSQL JSONB normalized embeddings, exact cosine + BM25 + RRF. No pgvector installation requirement; separate DB roles/schemas planned.
- Groq Free, openai/gpt-oss-20b, mock default until explicitly configured. Published quota checked 2026-12-17: 10 RPM, 100 RPD, 8K TPM, 200K TPD. Account limits may differ. No paid upgrade. https://console.groq.com/docs/rate-limits
- Custom orchestrator, two planned LLM calls, no native tool calling in same strict structured-output request. Java validates tool requests.
- Seeded demo accounts with environment-supplied passwords; no public privileged registration.
- Markdown/plain text policy upload first; no PDF ingestion requirement in MVP.
- Day 1 health-only services; auth, DB and workflow deferred to subsequent scheduled phases.

## Day 2 (2026-12-18)
- Keep VersionWise's Nimbus HS256, Spring Security resource server, BCrypt, DTO normalization, UUID/JPA user repository, but use exceptiondesk issuer, audience, UUID subject, token_use and exactly one role. Explicit expiration is required; no clock-skew allowance for this single-service MVP. Future internal tokens must be distinct in purpose and audience.
- Use PostgreSQL business schema, with dedicated non-superuser schema owner for Flyway and runtime in local MVP; no permissions to future policy schema. Separating migrations and least-privilege runtime DB users is a production follow-up.
- Check live active state and role on each bearer request. Costs one repository lookup, but revokes access on disable/role change without waiting for expiry. No refresh or logout/revocation list yet. JWT length check is a floor; generate high-entropy random secret.
- Opt-in startup-only demo seeding with three fixed synthetic emails and distinct environment-supplied passwords. INSERT ON CONFLICT preserves passwords and roles; collisions with incorrect roles fail startup. No public signup, no password reset or public user mutation API.
- Admin-only read endpoint provides real role authorization check; no role-probe/placeholder routes. Method-level guard plus default-deny HTTP route rules. Day 3+ add role rules as endpoints arrive; resource ownership comes with case data.
- Spring Boot reads process env; local PowerShell helper prompts without saving secrets. Existing .env untouched. JWT key generated for terminal session only; deployment will use stable secret management.
- Springdoc OpenAPI 2.10.2 is in compatible Spring Boot 3.5.x range (official compatibility: https://springdoc.org/v2/). Maven artifact resolution and swagger runtime are pending local verification.
- Real PostgreSQL integration test DB, not H2. Health and JWT unit tests can run without any database. Login brute-force rate limiting, TLS deployment, audit of account changes, pagination and admin user management are deferred; do not expose the local demo deployment publicly before security hardening.

## Day 3 (2026-12-21)
- Retain the three finalized categories only. No payment/inventory expansion.
- Use database foreign keys plus scalar UUID JPA mappings; no lazy ORM relationship serialization. Explicit batch event read, stable bounded pagination, DTOs, and no direct entity exposure.
- Day 3 orders are read-only and synthetic, independently opt-in via DEMO_BUSINESS_DATA_ENABLED. Production admin order ingestion/management is not a Day 3 requirement; no real personal data.
- Case creation ANALYST only; authenticated JWT identity is authoritative, initialized OPEN and unassigned. Analyst sees creator/assignee cases only, hidden case IDs give 404. ADMIN and MANAGER read all. Analyze permitted shared order catalog because MVP is a single internal organization; multi-tenant access not implemented.
- Explicit DB constraints and indexes, enum strings, JPA @Version, UTC timestamps. Money stored NUMERIC(12,2), calculated using BigDecimal; no shipping/tax.
- Case creation idempotency and audit, workflow actions, assignment role validation and optimistic conflict handling are Day 4. Do not mistake @Version alone for full workflow/concurrency guarantees.

## Day 4
- Require Idempotency-Key on every case mutation, including Day 3 create. Scope across actor+key; operation/path and canonical DTO content hash. Reserve before mutation with PostgreSQL unique conflict handling; replay only after role/resource checks. No successful partial records; all writes in same transaction. Retain keys indefinitely in local MVP; production retention and privacy policy deferred.
- ExpectedVersion plus JPA @Version; intermediate flush before investigation attempt allocation and final decision. 409 on stale or illegal transition, rollback of attempted mutations.
- Manager assigns active analyst only in OPEN, INVESTIGATION_FAILED, REJECTED. Analyst may investigate/submit assigned cases; creator-only visibility is not mutation authorization. Admin read only. Manager-only active analyst directory.
- Store each investigation attempt and one separate decision per attempt. Approval/rejection explicitly refers to latest successful attempt, no real-world mutation. Audit creation backfill for Day 3, append-only by application convention. JDBC JSONB and unique-key reservation alongside JPA under shared transaction.
- Pure local mock, OFF by default. Missing line items produces persisted failed attempt for retry test. No real external call; Day 7 split transactions and recovery. Do not label local mock output AI/RAG.

## Day 5 (2026-12-22)
- User confirmed Python 3.12.9 with .desk and installed dependencies. Add .desk to gitignore. Single Groq runtime provider as explicitly requested; no fallback or provider mocks in app. HTTP transport/in-memory doubles in tests only.
- AI role owns separate ai schema; explicit migrations and immutable policy versions. JSONB normalized BGE arrays rather than pgvector installation; exact retrieval capped at 2000. Character-based whitespace-aware chunks; no PDF parsing. Positive-IDF BM25 implemented directly for transparency/tiny corpus; previously installed rank-bm25 not required.
- Internal shared secret, service-specific env, loopback, no credential logging. First live Groq check performed only by user. No changes to Java, Day 4 local workflow simulation remains until integration. Demo policies fictional.

## Day 6 (2026-12-22)
- Four distinct components, custom fixed orchestrator, dynamic allowlisted read-only tool selection with required checks. Groq only in classification and resolution. No runtime mock provider, no arbitrary tool calls or business mutations.
- Day 6 synthetic supplied snapshot (matches Java OrderDetail nested camelCase), scope match order_id and duplicate-check, bounded lists. No real Java scope authorization or case persistence yet. Do not expose raw endpoint publicly. Do not send real personal data; omit tracking/customer reference/carrier event free text/proof text from Groq prompts. 
- Use declared category for policy/action control; classifier mismatch escalates. Evidence groups and category-specific policy citations enforced for nonmanual recommendations. Unknown refs/wrong action -> explicit manual-review rule, not fabricated Groq output. Insufficient evidence -> no resolution call, provider errors propagate. No claim that valid citations entail factual correctness; manager review remains required.
- Trace returned; persistence and idempotent remote orchestration Day 7. 15 new integration/unit-style tests using test-only HTTPX transport/retrieval, no quota usage. 


## Day 7 (2026-12-23)
- User-uploaded backend source is authoritative; reorganize domain into layered packages with imports/visibility updated. Avoid splitting into separate Maven modules under strict deadline.
- Use backend-derived minimized snapshot rather than callbacks; avoids scope tokens, network fanout and model-supplied IDs. Java authorizes assigned case and verifies response IDs/references, eligible coherent shipment group and action before storage.
- Separate transactions via dedicated Spring bean; case pessimistic lock serializes begin/finalize while @Version protects other workflow edits. Durable actor+key reservation, attempt link, fixed bounded lease, scheduler recovery. Not exactly-once external inference; no automatic retry. Explicit failure preserved using existing Day 4 response contract. Old mock is regression fixture profile only.
- Correct observed date reasoning error by rendering recommendation explanation from deterministic evidence findings/as-of; Groq still selects action and citations. Do not publish unvalidated draft prose or claim semantic guarantee. Manager remains required.
- V4 additive migration, no prior migration changes. No new dependencies. User local Maven/PostgreSQL/Groq gate required.


## Day 8 (2026-12-23)
- User asked to build UI before manual live verification; 79 existing Java/Python automated tests passed. Combine Day 7/8 live gate via UI, not a substitute for negative automated tests.
- React, Vite, CSS and native Fetch without component libraries. Minimal three-role workspace and public Spring APIs only. No fake demo data or client-side duplicated business logic in runtime. Page-level filters are labeled; no new backend API.
- Store tab-session JWT, revalidate server user, clear on 401/logout; unresolved per-actor POST keys retained for explicit same-body retries. No client Groq credentials. No automatic investigation retries; backend authoritative.
