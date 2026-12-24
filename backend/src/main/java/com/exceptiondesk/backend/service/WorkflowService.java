package com.exceptiondesk.backend.service;

import com.exceptiondesk.backend.entity.ExceptionCase;
import com.exceptiondesk.backend.enums.CaseStatus;
import com.exceptiondesk.backend.integration.ai.LocalMockInvestigator;
import com.exceptiondesk.backend.repository.ExceptionCaseRepository;
import com.exceptiondesk.backend.repository.WorkflowStore;

import com.exceptiondesk.backend.auth.dto.UserResponse;
import com.exceptiondesk.backend.dto.BusinessDtos.*;
import com.exceptiondesk.backend.dto.WorkflowDtos.*;
import com.exceptiondesk.backend.enums.UserRole;
import com.exceptiondesk.backend.repository.UserRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import java.util.UUID;

@Service
public class WorkflowService {
    private final ExceptionCaseRepository cases;
    private final UserRepository users;
    private final WorkflowStore store;
    private final IdempotencyService idempotency;
    private final BusinessService business;
    private final LocalMockInvestigator simulator;
    private final boolean mockEnabled;

    public WorkflowService(ExceptionCaseRepository cases, UserRepository users, WorkflowStore store,
                           IdempotencyService idempotency, BusinessService business, java.util.Optional<LocalMockInvestigator> simulator,
                           @Value("${app.workflow.mock-investigation-enabled:false}") boolean mockEnabled) {
        this.cases = cases;
        this.users = users;
        this.store = store;
        this.idempotency = idempotency;
        this.business = business;
        this.simulator = simulator.orElse(null);
        this.mockEnabled = mockEnabled && this.simulator != null;
    }

    @Transactional
    public CaseResponse assign(UUID id, UUID actor, UserRole role, String key, AssignRequest request) {
        requireRole(role, UserRole.MANAGER);
        ExceptionCase c = visibleCase(id, actor, role);
        return idempotency.execute(actor, key, "assign:" + id, request, CaseResponse.class, () -> {
            c.checkVersion(request.expectedVersion());
            var analyst = users.findById(request.analystId()).orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.BAD_REQUEST, "Assignee must be an active analyst"));
            if (!analyst.isActive() || analyst.getRole() != UserRole.ANALYST)
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Assignee must be an active analyst");
            UUID previous = c.getAssignedTo();
            c.assign(analyst.getId());
            cases.saveAndFlush(c);
            // Avoid null values in Map.of; use explicit old/new assignment details.
            var details = new java.util.LinkedHashMap<String, Object>();
            details.put("previousAssignee", previous);
            details.put("assignedTo", analyst.getId());
            store.audit(id, actor, null, "CASE_ASSIGNED", c.getStatus(), c.getStatus(), details);
            return CaseResponse.from(c);
        });
    }

    @Transactional
    public WorkflowResult investigateLocally(UUID id, UUID actor, UserRole role, String key, StartRequest request) {
        ExceptionCase c = assignedCase(id, actor, role);
        return idempotency.execute(actor, key, "investigate:" + id, request, WorkflowResult.class, () -> {
            if (!mockEnabled) throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Local workflow fixture is disabled");
            c.checkVersion(request.expectedVersion());
            CaseStatus before = c.getStatus();
            c.startInvestigation();
            // Flush the optimistic version BEFORE allocating an attempt; concurrent writers cannot both win.
            cases.saveAndFlush(c);
            UUID investigationId = store.start(id, actor, "LOCAL_WORKFLOW_MOCK");
            store.audit(id, actor, investigationId, "INVESTIGATION_STARTED", before, c.getStatus(),
                    Map.of("provider", "LOCAL_WORKFLOW_MOCK"));

            // This is pure, bounded local work. Day 7 remote calls MUST occur outside this transaction.
            var result = simulator.simulate(c, business.order(c.getOrderId()));
            if (result.errorCode() == null) {
                store.complete(investigationId, result.evidence(), result.recommendation());
                c.investigationSucceeded();
                cases.saveAndFlush(c);
                store.audit(id, actor, investigationId, "INVESTIGATION_COMPLETED",
                        CaseStatus.INVESTIGATING, c.getStatus(), Map.of("provider", "LOCAL_WORKFLOW_MOCK"));
            } else {
                store.fail(investigationId, result.errorCode(), result.evidence());
                c.investigationFailed();
                cases.saveAndFlush(c);
                store.audit(id, actor, investigationId, "INVESTIGATION_FAILED",
                        CaseStatus.INVESTIGATING, c.getStatus(), Map.of("errorCode", result.errorCode()));
            }
            return new WorkflowResult(CaseResponse.from(c), store.get(id, investigationId));
        });
    }

    @Transactional
    public WorkflowResult submit(UUID id, UUID actor, UserRole role, String key, SubmitRequest request) {
        ExceptionCase c = assignedCase(id, actor, role);
        return idempotency.execute(actor, key, "submit:" + id, request, WorkflowResult.class, () -> {
            c.checkVersion(request.expectedVersion());
            InvestigationResponse investigation = currentSuccessful(id, request.investigationId());
            CaseStatus before = c.getStatus();
            c.submitRecommendation();
            cases.saveAndFlush(c);
            store.audit(id, actor, investigation.id(), "RECOMMENDATION_SUBMITTED", before, c.getStatus(), Map.of());
            return new WorkflowResult(CaseResponse.from(c), investigation);
        });
    }

    @Transactional
    public WorkflowResult decide(UUID id, UUID actor, UserRole role, String key, DecideRequest request, boolean approve) {
        requireRole(role, UserRole.MANAGER);
        ExceptionCase c = visibleCase(id, actor, role);
        return idempotency.execute(actor, key, (approve ? "approve:" : "reject:") + id, request,
                WorkflowResult.class, () -> {
            c.checkVersion(request.expectedVersion());
            InvestigationResponse investigation = currentSuccessful(id, request.investigationId());
            if (investigation.approval() != null) throw conflict("This investigation already has a decision");
            CaseStatus before = c.getStatus();
            c.decide(approve);
            cases.saveAndFlush(c);
            store.decide(investigation.id(), actor, approve, request.reason());
            store.audit(id, actor, investigation.id(), approve ? "APPROVAL_GRANTED" : "APPROVAL_REJECTED",
                    before, c.getStatus(), Map.of("reason", request.reason().strip()));
            return new WorkflowResult(CaseResponse.from(c), store.get(id, investigation.id()));
        });
    }

    @Transactional(readOnly = true)
    public PageResponse<InvestigationResponse> investigations(UUID id, UUID actor, UserRole role, int page, int size) {
        visibleCase(id, actor, role);
        validatePage(page, size);
        return store.investigations(id, page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditResponse> audit(UUID id, UUID actor, UserRole role, int page, int size) {
        visibleCase(id, actor, role);
        validatePage(page, size);
        return store.audit(id, page, size);
    }

    @Transactional(readOnly = true)
    public PageResponse<UserResponse> assignees(UserRole role, int page, int size) {
        requireRole(role, UserRole.MANAGER);
        validatePage(page, size);
        return PageResponse.from(users.findByRoleAndActiveTrue(UserRole.ANALYST,
                PageRequest.of(page, size, Sort.by("email").ascending())).map(UserResponse::from));
    }

    private InvestigationResponse currentSuccessful(UUID caseId, UUID requested) {
        InvestigationResponse latest = store.latest(caseId).orElseThrow(() -> conflict("No investigation exists"));
        if (!latest.id().equals(requested) || !"SUCCEEDED".equals(latest.status()))
            throw conflict("Only the latest successful investigation can be submitted or decided");
        return latest;
    }

    private ExceptionCase visibleCase(UUID id, UUID actor, UserRole role) {
        ExceptionCase c = cases.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found"));
        if (role == UserRole.ANALYST && !actor.equals(c.getCreatedBy()) && !actor.equals(c.getAssignedTo()))
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found");
        return c;
    }

    private ExceptionCase assignedCase(UUID id, UUID actor, UserRole role) {
        requireRole(role, UserRole.ANALYST);
        ExceptionCase c = visibleCase(id, actor, role);
        if (!actor.equals(c.getAssignedTo())) throw new AccessDeniedException("Only the assigned analyst may act");
        return c;
    }

    private static void requireRole(UserRole actual, UserRole required) {
        if (actual != required) throw new AccessDeniedException("Operation not permitted");
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    private static void validatePage(int page, int size) {
        if (page < 0 || size < 1 || size > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be nonnegative and size must be 1–100");
    }
}
