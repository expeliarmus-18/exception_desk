package com.exceptiondesk.backend.integration.ai;

import com.exceptiondesk.backend.entity.ExceptionCase;

import com.exceptiondesk.backend.dto.BusinessDtos.OrderDetail;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;

/** Pure local simulator. No model, policies, external tools or network calls. */
@Component
@Profile("workflow-fixture")
public class LocalMockInvestigator {
    public record Result(JsonNode evidence, JsonNode recommendation, String errorCode) {}
    private final ObjectMapper mapper;
    public LocalMockInvestigator(ObjectMapper mapper) { this.mapper = mapper; }

    public Result simulate(ExceptionCase c, OrderDetail order) {
        ObjectNode evidence = mapper.createObjectNode();
        evidence.put("source", "LOCAL_WORKFLOW_MOCK");
        evidence.put("caseId", c.getId().toString());
        evidence.put("category", c.getCategory().name());
        evidence.put("reportedIssue", c.getDescription());
        evidence.set("orderSnapshot", mapper.valueToTree(order));
        if (order.items().isEmpty()) return new Result(evidence, null, "MISSING_ORDER_ITEMS");

        String reason = switch (c.getCategory()) {
            case DELAYED_SHIPMENT -> "Review expected delivery and shipment events before contacting the carrier.";
            case DELIVERED_NOT_RECEIVED -> "Verify carrier evidence and the customer's report before deciding a resolution.";
            case INCORRECT_OR_DAMAGED_PRODUCT -> "Compare ordered items with the reported issue and request supporting evidence.";
        };
        ObjectNode recommendation = mapper.createObjectNode();
        recommendation.put("source", "LOCAL_WORKFLOW_MOCK");
        recommendation.put("action", "MANUAL_REVIEW");
        recommendation.put("reason", reason);
        recommendation.put("limitations", "Simulated workflow result only. No AI or company policy evaluation was performed.");
        return new Result(evidence, recommendation, null);
    }
}
