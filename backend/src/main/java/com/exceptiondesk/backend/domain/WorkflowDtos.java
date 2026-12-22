package com.exceptiondesk.backend.domain;

import com.exceptiondesk.backend.domain.BusinessDtos.CaseResponse;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.*;
import java.time.Instant;
import java.util.UUID;

public final class WorkflowDtos {
    private WorkflowDtos() {}

    public record AssignRequest(@NotNull UUID analystId, @NotNull @PositiveOrZero Long expectedVersion) {}
    public record StartRequest(@NotNull @PositiveOrZero Long expectedVersion) {}
    public record SubmitRequest(@NotNull UUID investigationId, @NotNull @PositiveOrZero Long expectedVersion) {}
    public record DecideRequest(@NotNull UUID investigationId, @NotNull @PositiveOrZero Long expectedVersion,
                                @NotBlank @Size(max = 1000) String reason) {}

    public record ApprovalResponse(UUID id, UUID investigationId, UUID decidedBy, String decision,
                                   String reason, Instant decidedAt) {}
    public record InvestigationResponse(UUID id, UUID caseId, int attempt, UUID requestedBy, String provider,
                                        String status, JsonNode evidence, JsonNode recommendation, String errorCode,
                                        Instant startedAt, Instant finishedAt, ApprovalResponse approval) {}
    public record WorkflowResult(CaseResponse caseData, InvestigationResponse investigation) {}
    public record AuditResponse(long id, UUID caseId, UUID actorId, UUID investigationId, String action,
                                String fromStatus, String toStatus, JsonNode details, Instant occurredAt) {}
}
