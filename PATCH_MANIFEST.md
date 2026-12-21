# Day 3 patch — Business domain

Baseline: saved Day 2 patch applied; user reports commit 373f6e2. Apply to feature/day03-business-domain after confirming clean Git status. Root-relative archive; no deletions.

## Added
- `DAY03_SETUP.md`
- `backend/src/main/java/com/exceptiondesk/backend/domain/BusinessController.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/BusinessDtos.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/BusinessOrder.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/BusinessOrderRepository.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/BusinessService.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/CaseStatus.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/DemoBusinessSeeder.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/ExceptionCase.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/ExceptionCaseRepository.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/ExceptionCategory.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/OrderItem.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/OrderItemRepository.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/OrderStatus.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/Shipment.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/ShipmentEvent.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/ShipmentEventRepository.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/ShipmentRepository.java`
- `backend/src/main/java/com/exceptiondesk/backend/domain/ShipmentStatus.java`
- `backend/src/main/resources/db/migration/V2__create_business_domain.sql`
- `backend/src/test/java/com/exceptiondesk/backend/BusinessDomainIntegrationTest.java`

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
- `backend/src/main/resources/application.yaml`

No actual credentials, dependencies, compiled outputs, V1 edits, AI or frontend changes. See DAY03_SETUP.md. Source authored but not compiled or DB-tested in this workspace (no compiler/Maven/PostgreSQL). Local complete test suite is required.
