# Day 4 patch — Case workflow and human decisions

Baseline: saved Day 3 source artifact, 23 tests and 8 manual checks passed as reported. Merge Day 3 and branch feature/day04-workflow before applying. Root-relative archive; no deletions.

## Added
- `DAY04_SETUP.md`
- `backend/src/main/java/com/exceptiondesk/backend/domain/IdempotencyService.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/LocalMockInvestigator.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/WorkflowController.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/WorkflowDtos.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/WorkflowService.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/WorkflowStore.java`
- `backend/src/main/resources/db/migration/V3__create_case_workflow.sql`
- `backend/src/test/java/com/exceptiondesk/backend/WorkflowIntegrationTest.java`

## Modified
- `.env.example`
- `API_CONTRACT.md`
- `ARCHITECTURE.md`
- `DECISIONS.md`
- `HANDOFF.md`
- `PATCH_MANIFEST.md`
- `PROJECT_STATE.md`
- `README.md`
- `backend/src/main/java/com/exceptiondesk/backend/config/SecurityConfig.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/BusinessController.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/BusinessService.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/ExceptionCase.java`
- `backend/src/main/java/com/exceptiondesk/backend/error/GlobalExceptionHandler.java`
- `backend/src/main/java/com/exceptiondesk/backend/repository/UserRepository.java`
- `backend/src/main/resources/application.yaml`
- `backend/src/test/java/com/exceptiondesk/backend/BusinessDomainIntegrationTest.java`

Preserves V1 and V2, Maven POM, scripts, AI/frontend. No real credentials/build artifacts included. Adds required Idempotency-Key to POST /api/cases. Day 4 local simulator, not actual AI. See DAY04_SETUP.md. Main sources except untouched OpenApiConfig compiled; 19 standalone smoke assertions passed; full DB/Maven tests pending.
