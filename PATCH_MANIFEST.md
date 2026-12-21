# Day 2 patch — Backend Foundation and Security

Expected baseline: latest saved ExceptionDesk-Day01-Foundation.zip (revision 4, 29 files) plus user-reported successful local Day 1 tests/build and initial commit. The actual full current Git working tree was not supplied; preserve any local edits. Commit the previous stable phase first. Extract into the ExceptionDesk repository root, not VersionWise. Only files listed below are included.

## Added files
- `DAY02_SETUP.md`
- `backend/src/main/java/com/exceptiondesk/backend/auth/AuthService.java`
- `backend/src/main/java/com/exceptiondesk/backend/auth/DemoAccountSeeder.java`
- `backend/src/main/java/com/exceptiondesk/backend/auth/dto/AuthResponse.java`
- `backend/src/main/java/com/exceptiondesk/backend/auth/dto/LoginRequest.java`
- `backend/src/main/java/com/exceptiondesk/backend/auth/dto/UserResponse.java`
- `backend/src/main/java/com/exceptiondesk/backend/config/OpenApiConfig.java`
- `backend/src/main/java/com/exceptiondesk/backend/config/SecurityConfig.java`
- `backend/src/main/java/com/exceptiondesk/backend/controller/AdminUserController.java`
- `backend/src/main/java/com/exceptiondesk/backend/controller/AuthController.java`
- `backend/src/main/java/com/exceptiondesk/backend/entity/User.java`
- `backend/src/main/java/com/exceptiondesk/backend/entity/UserRole.java`
- `backend/src/main/java/com/exceptiondesk/backend/error/ApiProblems.java`
- `backend/src/main/java/com/exceptiondesk/backend/error/GlobalExceptionHandler.java`
- `backend/src/main/java/com/exceptiondesk/backend/repository/UserRepository.java`
- `backend/src/main/resources/db/migration/V1__create_app_users.sql`
- `backend/src/test/java/com/exceptiondesk/backend/SecurityIntegrationTest.java`
- `backend/src/test/java/com/exceptiondesk/backend/config/JwtSecurityTest.java`
- `scripts/day02-env.ps1`

## Modified files
- `.env.example`
- `API_CONTRACT.md`
- `ARCHITECTURE.md`
- `DECISIONS.md`
- `HANDOFF.md`
- `PATCH_MANIFEST.md`
- `PROJECT_STATE.md`
- `README.md`
- `backend/pom.xml`
- `backend/src/main/resources/application.yaml`
- `backend/src/test/java/com/exceptiondesk/backend/HealthControllerTest.java`
## Deletions
None. No AI-service or frontend source changes. No actual .env, credentials, compiled files, IDE metadata, caches or generated dependencies are included. Synthetic passwords in integration tests are test fixtures only, not application secrets.

## Installation and environment
See DAY02_SETUP.md. Apply to clean Day 1 Git state, review diff, then create the non-superuser role and business schema in the existing exceptiondesk database. Create the separate exceptiondesk_test database, its distinct role, and business schema for integration tests. Flyway applies V1 automatically at startup; Hibernate validates. No destructive migration. Never run the test suite against the normal database. Secrets are provided interactively with scripts/day02-env.ps1; do not overwrite existing .env. New variables in .env.example: DEMO_ACCOUNTS_ENABLED, DEMO_ADMIN_PASSWORD, DEMO_ANALYST_PASSWORD, DEMO_MANAGER_PASSWORD, SWAGGER_ENABLED, TEST_DB_URL, TEST_DB_USERNAME, TEST_DB_PASSWORD.

## Tests
PowerShell, after DB role/schema setup, from repo root:
- `. .\scripts\day02-env.ps1`
- `cd backend; .\mvnw.cmd -Dtest=HealthControllerTest,JwtSecurityTest test`
- `.\mvnw.cmd spring-boot:run` then verify health, login, /me, admin listing and Swagger.
- From root in PowerShell: `. .\scripts\day02-env.ps1 -TestOnly`, then `cd backend; .\mvnw.cmd test`.

Expected: successful V1 migration, successful health and all role-specific login/profile checks, ADMIN only users list, 400/401/403 ProblemDetail responses. No self-registration. Full automated tests require real PostgreSQL; no H2.

## Verification and limitations
- Core Java sources excluding OpenApiConfig compiled with Java 21 and Spring Boot 3.5.16 / Security 6.5.11 jars from the supplied VersionWise packaged application.
- Independent direct BCrypt/JWT checks: 13 passed (fake repository; no DB).
- Embedded Spring Boot HTTP smoke checks: 13 passed (fake repository; no DB).
- Maven distribution download failed in this environment; no full Maven build, actual PostgreSQL migration, JUnit run, or springdoc compilation/runtime verification was possible. These remain required locally. The included integration tests exercise DB migration, seeded accounts, login, invalid credentials, validation, JWT rejection, disabled account, role change, role checks, CORS and swagger.
- No rate limiting, refresh tokens, password reset or public account mutations in Day 2. No business-domain features yet. Public deployment hardening deferred; intended for local demo only.

## Rollback
Before applying, commit Day 1. If the patch fails, review errors first. To recover known source files after backing up any new work, restore the Day 1 commit in a new branch or revert the Day 2 commit; do not blindly reset your working tree. V1 does not change existing VersionWise/public tables. A source rollback may leave the new business schema and seed data intact; never drop a schema or database without verifying it contains only disposable ExceptionDesk test/demo data and backing it up. Flyway clean is disabled. If V1 is applied, future fixes should use a new migration instead of modifying an applied migration.

After local verification commit: feat: add PostgreSQL migrations and JWT role-based security
