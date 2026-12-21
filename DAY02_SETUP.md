# Day 2 setup — Windows 11

Use the current ExceptionDesk Git repository, not VersionWise. Day 1 was reported committed and verified locally. The patch is based on the latest saved Day 1 foundation archive (29 files, revision 4). If your local source has diverged, review the changes before overwriting; preserve unrelated work and your actual .env, package lock and local settings.

## 1. Back up and apply

In PowerShell, from your ExceptionDesk repository root:

```powershell
git status
git log -1 --oneline
```

If there are uncommitted Day 1 source changes, commit the intended source changes first. Do not commit .env, credentials or generated output.

Download the new ZIP. Extract to a temporary folder, check PATCH_MANIFEST.md, then extract/copy into the **repository root** (the ZIP contains backend/ and root docs, not an extra enclosing directory). You can use:

```powershell
Expand-Archive -LiteralPath "$HOME\Downloads\ExceptionDesk-Day02-BackendSecurity.zip" -DestinationPath . -Force
git status --short
git diff --stat
```

Change the download path if necessary. Review git diff before running changes. Do not use git add . until checking the files.

## 2. Create database login and schema

Your database exceptiondesk already exists. Do not drop or recreate it and do not touch VersionWise. The following actions are once only, as a local PostgreSQL administrator. The normal backend login must never be the PostgreSQL superuser.

Open psql (SQL Shell, or PowerShell if psql is on PATH):
```powershell
psql -U postgres -d postgres
```
Enter the existing PostgreSQL admin password locally. If the admin name/port differs, change the connection options. At the **psql** prompt:
```sql
CREATE ROLE exceptiondesk_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION;
\password exceptiondesk_app
GRANT CONNECT ON DATABASE exceptiondesk TO exceptiondesk_app;
\c exceptiondesk
CREATE SCHEMA business AUTHORIZATION exceptiondesk_app;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
\dn+
```
The \password command prompts securely; use a strong unique password and retain it locally. The schema business must be owned by exceptiondesk_app. If the role/schema already exists, don't recreate it, verify ownership instead and reuse the existing password. Do not execute destructive SQL. If using pgAdmin instead of psql, create the login via Login/Group Roles UI and set password in Definition, run the regular SQL commands in Query Tool connected to the right database (not the backslash psql commands).

Set up a **separate** integration-test database as the same PostgreSQL admin:
```sql
\c postgres
CREATE ROLE exceptiondesk_test_app LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION;
\password exceptiondesk_test_app
CREATE DATABASE exceptiondesk_test;
GRANT CONNECT ON DATABASE exceptiondesk_test TO exceptiondesk_test_app;
\c exceptiondesk_test
CREATE SCHEMA business AUTHORIZATION exceptiondesk_test_app;
REVOKE CREATE ON SCHEMA public FROM PUBLIC;
\q
```
Never grant the test role access to the application's business tables. Existing test DB? Verify the schema owner. CREATE DATABASE must execute outside a transaction. In pgAdmin, use the database creation UI or a standalone statement.

Flyway creates V1 and its history inside business. Hibernate validates the migrated schema rather than creating/changing it. The application role owns this schema for local Flyway DDL; production can split migration and runtime privileges later. Python's separate policy schema and role are Day 5.

## 3. Configure and start Spring Boot

From ExceptionDesk root, PowerShell:
```powershell
. .\scripts\day02-env.ps1
cd backend
.\mvnw.cmd -Dtest=HealthControllerTest,JwtSecurityTest test
.\mvnw.cmd spring-boot:run
```
The first Maven run needs internet to fetch new dependencies. Enter the database password and choose three different demo passwords, each 12–72 UTF-8 bytes. Keep them private. The script creates a cryptographically random JWT_SECRET in your **current terminal environment** and does not modify any files. Run Maven in the same PowerShell session. If your PowerShell execution policy blocks the local script, review it and use `Set-ExecutionPolicy -Scope Process -ExecutionPolicy RemoteSigned` (or use `Unblock-File .\scripts\day02-env.ps1` before dot-sourcing), not a global policy change. Alternatively set the listed environment variables yourself in IntelliJ Run Configuration.

Spring Boot resolves OS process environment variables in application.yaml placeholders. It does not automatically read the repository's .env; .env.example is a reference. Keep real credentials outside Git. The script does not touch your actual .env. The Day 1 FastAPI service has no environment loading logic yet; Python dotenv will be introduced when AI configuration is implemented in Day 5.

Check startup: Flyway applies migration V1 on first startup, Hibernate schema validation succeeds and Tomcat starts on 8080. Verify:
```powershell
Invoke-RestMethod http://localhost:8080/api/health
```
Expected: ExceptionDesk backend is running.

Demo provisioning is disabled by default. First run opts in and inserts missing synthetic accounts (admin@exceptiondesk.local, analyst@exceptiondesk.local, manager@exceptiondesk.local); existing accounts are not modified or reset on restart, and roles are never taken from public requests. When accounts exist, stop the backend and run the same script with -NoDemo on later starts; no need to provide demo passwords again. If you enter new seed passwords for existing accounts they do NOT change stored credentials. There is no reset API yet. JWTs last one hour; restarting with a newly generated signing key invalidates previous tokens. Reuse a securely managed stable key for deployment.

Swagger UI: http://localhost:8080/swagger-ui/index.html; OpenAPI JSON: http://localhost:8080/v3/api-docs. Set SWAGGER_ENABLED=false on a public deployment unless deliberately exposing docs.

## 4. Full integration tests

Stop Spring Boot (Ctrl+C) or use a second terminal. From root:
```powershell
. .\scripts\day02-env.ps1 -TestOnly
cd backend
.\mvnw.cmd test
```
The suite runs against exceptiondesk_test only (no H2). It migrates and creates test-only demo fixtures; the fixed synthetic fixture passwords apply to the test database only. It never needs the real application JWT secret. Results should report 0 failures and errors. Surefire reports are in backend/target/surefire-reports. If a previous interrupted test left a fixture disabled or its role changed, repair the fixture in the test database only; do not modify application users.

## 5. Essential Postman checks

- GET http://localhost:8080/api/health → 200.
- POST http://localhost:8080/api/auth/login with Body > raw > JSON:
  ```json
  {"email":"admin@exceptiondesk.local","password":"<your local demo admin password>"}
  ```
  Expect 200, accessToken, tokenType Bearer, expiresIn 3600 and user.role ADMIN. Optionally save token in a local-only Postman variable. Never share tokens or passwords.
- GET /api/auth/me with Authorization > Bearer Token → 200; without token → 401.
- GET /api/admin/users using admin's token → 200 and a list of accounts, without password hashes.
- Repeat login for analyst and manager. Each token allows /api/auth/me but /api/admin/users returns 403.
- Wrong password → 401; invalid body → 400. POST /api/auth/register is denied, no public registration.
- Swagger: click Authorize and paste a token without the literal Bearer prefix; try /api/auth/me.
- Restart backend without demo seeding; existing demo login works, no duplicate records.

## 6. Inspect database safely (pgAdmin in exceptiondesk)

```sql
SELECT id, email, role, active, created_at FROM business.app_users ORDER BY email;
SELECT version, description, success FROM business.flyway_schema_history ORDER BY installed_rank;
```
Expect three demo accounts and successful V1 after seeding. Never print password hashes or tokens in chat/screenshots.

## 7. Commit after verification

```powershell
cd ..
git status --short
git diff --check
git add backend scripts/day02-env.ps1 .env.example DAY02_SETUP.md README.md PROJECT_STATE.md ARCHITECTURE.md DECISIONS.md API_CONTRACT.md HANDOFF.md PATCH_MANIFEST.md
git diff --cached --stat
git commit -m "feat: add PostgreSQL migrations and JWT role-based security"
```

If any check fails, stop and share the exact first relevant error (redact passwords, keys, tokens). Do not undo working changes or proceed to Day 3 until the Day 2 gate is satisfied.
