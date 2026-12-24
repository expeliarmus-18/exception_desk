package com.exceptiondesk.backend.integration.ai;

import com.exceptiondesk.backend.dto.BusinessDtos.OrderDetail;
import com.exceptiondesk.backend.enums.ExceptionCategory;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.UUID;

/** Internal-only contract: all identifiers and snapshot data originate in Spring. */
public record AiInvestigationRequest(
        @JsonProperty("investigation_id") UUID investigationId,
        @JsonProperty("case_id") UUID caseId,
        @JsonProperty("order_id") UUID orderId,
        ExceptionCategory category,
        String description,
        OrderDetail snapshot) {}
