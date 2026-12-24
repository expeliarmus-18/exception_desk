package com.exceptiondesk.backend.controller;

import com.exceptiondesk.backend.service.WorkflowService;
import com.exceptiondesk.backend.service.InvestigationService;

import com.exceptiondesk.backend.auth.dto.UserResponse;
import com.exceptiondesk.backend.dto.BusinessDtos.*;
import com.exceptiondesk.backend.dto.WorkflowDtos.*;
import com.exceptiondesk.backend.enums.UserRole;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@PreAuthorize("hasAnyRole('ADMIN','ANALYST','MANAGER')")
public class WorkflowController {
    private final WorkflowService workflow;
    private final InvestigationService investigations;
    public WorkflowController(WorkflowService workflow, InvestigationService investigations) {
        this.workflow = workflow;
        this.investigations = investigations;
    }

    private static UUID actor(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
    private static UserRole role(Jwt jwt) { return UserRole.valueOf(jwt.getClaimAsString("role")); }

    @PostMapping("/cases/{id}/assign")
    @PreAuthorize("hasRole('MANAGER')")
    public CaseResponse assign(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt,
                               @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody AssignRequest request) {
        return workflow.assign(id, actor(jwt), role(jwt), key, request);
    }

    @PostMapping("/cases/{id}/investigate")
    @PreAuthorize("hasRole('ANALYST')")
    public WorkflowResult investigate(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt,
                                      @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody StartRequest request) {
        return investigations.investigate(id, actor(jwt), role(jwt), key, request);
    }

    @PostMapping("/cases/{id}/submit")
    @PreAuthorize("hasRole('ANALYST')")
    public WorkflowResult submit(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt,
                                 @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody SubmitRequest request) {
        return workflow.submit(id, actor(jwt), role(jwt), key, request);
    }

    @PostMapping("/cases/{id}/approve")
    @PreAuthorize("hasRole('MANAGER')")
    public WorkflowResult approve(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt,
                                  @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody DecideRequest request) {
        return workflow.decide(id, actor(jwt), role(jwt), key, request, true);
    }

    @PostMapping("/cases/{id}/reject")
    @PreAuthorize("hasRole('MANAGER')")
    public WorkflowResult reject(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt,
                                 @RequestHeader("Idempotency-Key") String key, @Valid @RequestBody DecideRequest request) {
        return workflow.decide(id, actor(jwt), role(jwt), key, request, false);
    }

    @GetMapping("/cases/{id}/investigations")
    public PageResponse<InvestigationResponse> investigations(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return workflow.investigations(id, actor(jwt), role(jwt), page, size);
    }

    @GetMapping("/cases/{id}/audit")
    public PageResponse<AuditResponse> audit(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return workflow.audit(id, actor(jwt), role(jwt), page, size);
    }

    @GetMapping("/assignees")
    @PreAuthorize("hasRole('MANAGER')")
    public PageResponse<UserResponse> assignees(@AuthenticationPrincipal Jwt jwt,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return workflow.assignees(role(jwt), page, size);
    }
}
