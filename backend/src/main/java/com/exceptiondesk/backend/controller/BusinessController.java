package com.exceptiondesk.backend.controller;

import com.exceptiondesk.backend.service.BusinessService;

import com.exceptiondesk.backend.dto.BusinessDtos.*;
import com.exceptiondesk.backend.enums.UserRole;
import jakarta.validation.Valid;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.*;
import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api")
@PreAuthorize("hasAnyRole('ADMIN','ANALYST','MANAGER')")
public class BusinessController {
    private final BusinessService service;

    public BusinessController(BusinessService service) { this.service = service; }

    private static UUID actor(Jwt jwt) { return UUID.fromString(jwt.getSubject()); }
    private static UserRole role(Jwt jwt) { return UserRole.valueOf(jwt.getClaimAsString("role")); }

    @GetMapping("/orders")
    public PageResponse<OrderSummary> orders(@RequestParam(defaultValue = "0") int page,
                                             @RequestParam(defaultValue = "20") int size) {
        return service.orders(page, size);
    }

    @GetMapping("/orders/{id}")
    public OrderDetail order(@PathVariable UUID id) { return service.order(id); }

    @GetMapping("/cases")
    public PageResponse<CaseResponse> cases(@AuthenticationPrincipal Jwt jwt,
                                           @RequestParam(defaultValue = "0") int page,
                                           @RequestParam(defaultValue = "20") int size) {
        return service.cases(actor(jwt), role(jwt), page, size);
    }

    @GetMapping("/cases/{id}")
    public CaseResponse getCase(@PathVariable UUID id, @AuthenticationPrincipal Jwt jwt) {
        return service.caseById(id, actor(jwt), role(jwt));
    }

    @PostMapping("/cases")
    @PreAuthorize("hasRole('ANALYST')")
    public ResponseEntity<CaseResponse> createCase(@Valid @RequestBody CreateCaseRequest request,
                                                   @AuthenticationPrincipal Jwt jwt,
                                                   @RequestHeader("Idempotency-Key") String key) {
        CaseResponse result = service.createCase(request, actor(jwt), role(jwt), key);
        return ResponseEntity.created(URI.create("/api/cases/" + result.id())).body(result);
    }
}
