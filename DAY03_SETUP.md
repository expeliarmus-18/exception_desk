# Day 3 — Business Domain (Windows PowerShell)

Baseline: user-confirmed Day 2 source and docs, commit 373f6e2 (security commit d771600), 14 automated tests and 8 Postman checks passed. The patch was authored against the local saved Day 2 artifact; the remote Git repository could not be fetched in the authoring environment. Review changed files before applying. No additional software or dependencies needed locally.

## 1. Apply patch
Stop Spring Boot. From your repository root check `git branch --show-current` and `git status --short`. You should be on feature/day03-business-domain with a clean tree. Extract the patch ZIP directly into the repository root (not a nested folder); allow the listed replacements. Preserve your own edits. The patch never replaces V1, .env, scripts/day02-env.ps1, Maven POM, AI or frontend source.
Run `git status --short` and review `git diff`.

## 2. Run the full automated gate
From the root, in PowerShell:
```powershell
. .\scripts\day02-env.ps1 -TestOnly
cd backend
.\mvnw.cmd clean test
```
Enter your existing local PostgreSQL test application user's password. No new database/user/schema required. Expected: 23 tests (14 baseline + 9 new), 0 failures, 0 errors, BUILD SUCCESS. Flyway applies V2 to the separate test database; Hibernate validates the tables. Mockito self-attachment warnings may still be visible; they are not failures.

Integration tests explicitly opt into demo fixtures and rollback per-test case/constraint writes. Never run against the development database. Failure gate: send the first relevant exception/Caused by, Maven summary, and the failing test name. Do not modify or delete Flyway history or edit an already applied V2 migration.

## 3. Start the development application
From the repo root in a fresh PowerShell terminal:
```powershell
. .\scripts\day02-env.ps1
$env:DEMO_BUSINESS_DATA_ENABLED = 'true'
cd backend
.\mvnw.cmd spring-boot:run
```
Use your previously configured development credentials. V2 creates five business tables. Demo data is inserted only when opted in, using stable fixture UUIDs and conflict-safe inserts. It adds three synthetic orders, three items, three shipments and nine shipment events; no cases are automatically created. Existing data is never overwritten. Do not enable demo data on a shared production deployment.

## 4. Quick API checks
Swagger: http://localhost:8080/swagger-ui/index.html (or Postman). Log in again as analyst using POST /api/auth/login, then set Authorization: Bearer <accessToken>.

GET /api/orders?page=0&size=20 — 200, find ED-DEMO-001/002/003; copy the real UUID of ED-DEMO-001.
GET /api/orders/{id} — 200, items, shipment and ordered events, totalAmount.
POST /api/cases — 201, Location header, OPEN, createdBy = analyst UUID, assignedTo = null, version = 0:
```json
{
  "orderId": "<paste the real order UUID>",
  "category": "DELAYED_SHIPMENT",
  "description": "The customer reports that the shipment has not arrived by the expected delivery date."
}
```
GET /api/cases and GET /api/cases/{id} — 200, new case visible to its creator.
Log in as manager and admin: GET case is 200; POST same case body is 403 for each. Without bearer: GET /api/orders is 401; POST /api/cases is 401.
Unknown order ID returns 404; invalid category or blank description returns 400.

Demo scenarios:
- ED-DEMO-001: shipment overdue, in transit; DELAYED_SHIPMENT.
- ED-DEMO-002: delivered scan but no recipient signature; DELIVERED_NOT_RECEIVED.
- ED-DEMO-003: delivered, synthetic customer report can describe wrong/damaged product; INCORRECT_OR_DAMAGED_PRODUCT.
Carrier evidence is intentionally incomplete: agents must not treat delivery proof as definitive proof of receipt or condition.

## 5. Commit ONLY after passing
From root:
```powershell
git status --short
git diff --check
git add .
git diff --cached --stat
git commit -m "feat: implement order shipment and exception case domain"
git push -u origin feature/day03-business-domain
```
Inspect staged files for credentials before committing. Day 4 should branch from verified Day 3 (merge or fast-forward main after review; do not skip the verified changes). Keep this feature branch until validation.

## Concepts to understand
- FK constraints protect references even if the application has a bug. UUIDs are IDs, orderNumber is a human-friendly business key.
- Explicit JPA scalar FK fields plus queries are chosen for this read-centric MVP; no lazy graph serialization or N+1 shipment event reads. The order detail uses one order query, one item query, one shipment query and one batched event query (plus the existing authentication lookup). Order and case lists are paginated and capped at 100.
- DTOs constrain inbound fields; actor identity and workflow status are set server-side. The case list filters in PostgreSQL before pagination, not after.
- `@Transactional` gives atomic case creation; `@Version` adds a future optimistic-locking mechanism for Day 4, not a complete concurrency workflow by itself.
- `BigDecimal` + NUMERIC(12,2) for exact money arithmetic; totalAmount is the sum of item subtotals, excluding tax and shipping.
- Separation of business facts from later AI recommendations. Spring remains source of truth.
- Day 3 create is not idempotent yet; a retry can create another case. Day 4 will implement idempotency and audit. No assignment, approval or update endpoints exist yet. Orders are read-only APIs backed by opt-in synthetic data; production order ingestion/admin CRUD is outside this MVP slice.
