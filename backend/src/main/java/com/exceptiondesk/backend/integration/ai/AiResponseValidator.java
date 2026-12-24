package com.exceptiondesk.backend.integration.ai;

import com.exceptiondesk.backend.dto.BusinessDtos.ShipmentResponse;
import com.exceptiondesk.backend.dto.BusinessDtos.EventResponse;
import com.exceptiondesk.backend.enums.ExceptionCategory;
import com.exceptiondesk.backend.enums.ShipmentStatus;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.springframework.stereotype.Component;

import java.util.*;
import java.time.Instant;
import java.time.format.DateTimeParseException;

/** Fail closed on out-of-scope or malformed upstream data; no model output executes a business action. */
@Component
public class AiResponseValidator {
    public record Validated(JsonNode evidence, JsonNode recommendation) {}
    private static final Set<String> TOOLS = Set.of("order","items","shipments","shipment_events","delivery_evidence");
    private static final List<String> STAGES = List.of("classification","order_investigation","policy_retrieval","resolution");

    public Validated validate(AiInvestigationRequest request, JsonNode result) {
        require(result != null && result.isObject());
        equal(result, "investigation_id", request.investigationId().toString());
        equal(result, "case_id", request.caseId().toString());
        equal(result, "order_id", request.orderId().toString());
        equal(result, "category", request.category().name());
        equal(result, "provider", "groq");
        require(result.path("requires_human_approval").isBoolean() && result.path("requires_human_approval").asBoolean());
        require(text(result,"model",200).length() > 0);

        JsonNode evidence = result.path("evidence"), rec = result.path("recommendation");
        require(evidence.isObject() && rec.isObject());
        equal(evidence, "snapshot_source", "SUPPLIED_SNAPSHOT");
        var snapshot = request.snapshot();
        Map<String,Set<String>> allowedSources = new HashMap<>();
        for (String tool : TOOLS) allowedSources.put(tool,new HashSet<>());
        allowedSources.get("order").add(snapshot.order().id().toString());
        snapshot.items().forEach(i -> allowedSources.get("items").add(i.id().toString()));
        snapshot.shipments().forEach(s -> {
            allowedSources.get("shipments").add(s.id().toString());
            allowedSources.get("delivery_evidence").add(s.id().toString());
            s.events().forEach(e -> allowedSources.get("shipment_events").add(e.id().toString()));
        });
        Set<String> executed = strings(evidence.path("executed_tools"),5);
        require(TOOLS.containsAll(executed) && executed.contains("order"));
        Map<String,String> factTools = new HashMap<>(), factSources = new HashMap<>();
        JsonNode facts = evidence.path("facts");
        require(facts.isArray() && facts.size() <= 36);
        for (JsonNode fact : facts) {
            String tool = text(fact,"tool",40), id = text(fact,"evidence_id",64);
            require(id.matches("E[1-9][0-9]*") && executed.contains(tool)
                    && allowedSources.get(tool).contains(text(fact,"source_id",36)));
            require(factTools.put(id,tool) == null);
            factSources.put(id,text(fact,"source_id",36));
            text(fact,"summary",1500);
        }

        JsonNode policies = result.path("policies");
        require(policies.isArray() && policies.size() <= 4);
        Map<String,String> categories = new HashMap<>();
        for (JsonNode p : policies) {
            String chunk = uuid(p,"chunk_id"), category = text(p,"category",40);
            uuid(p,"policy_id");
            require(category.equals("GENERAL") || category.equals(request.category().name()));
            require(categories.put(chunk,category) == null);
            require(p.path("policy_version").isIntegralNumber() && p.path("policy_version").asInt() > 0);
            text(p,"text",4000);
            text(p,"policy_code",100);
        }

        String action = text(rec,"action",80), source = text(rec,"source",20);
        String permitted = switch (request.category()) {
            case DELAYED_SHIPMENT -> "CHECK_CARRIER_STATUS";
            case DELIVERED_NOT_RECEIVED -> "REQUEST_CARRIER_INVESTIGATION";
            case INCORRECT_OR_DAMAGED_PRODUCT -> "REQUEST_PRODUCT_EVIDENCE";
        };
        require(action.equals(permitted) || action.equals("MANUAL_REVIEW"));
        require(source.equals("GROQ") || source.equals("GUARDRAIL"));
        text(rec,"summary",1500); text(rec,"rationale",12000);
        Set<String> refs = strings(rec.path("evidence_ids"),12), chunks = strings(rec.path("policy_chunk_ids"),4);
        require(factTools.keySet().containsAll(refs) && categories.keySet().containsAll(chunks));
        require(rec.path("missing_information").isArray());
        JsonNode groups = evidence.path("supporting_groups");
        require(groups.isArray() && groups.size() <= 5);
        Instant asOf;
        try { asOf=Instant.parse(text(evidence,"as_of",50)); }
        catch (DateTimeParseException ex) { throw new AiFailure("AI_RESPONSE_INVALID"); }
        boolean complete = false;
        for (JsonNode group : groups) {
            Set<String> ids = strings(group,12);
            require(!ids.isEmpty() && factTools.keySet().containsAll(ids));
            if (refs.containsAll(ids)
                    && snapshot.shipments().stream().anyMatch(s -> coherent(request.category(),s,asOf,ids,factTools,factSources)))
                complete = true;
        }
        JsonNode classification = result.path("classification");
        require(classification.isObject());
        require(TOOLS.containsAll(strings(classification.path("selected_tools"),5)));
        require(Set.of("DELAYED_SHIPMENT","DELIVERED_NOT_RECEIVED","INCORRECT_OR_DAMAGED_PRODUCT")
                .contains(text(classification,"category",40)));
        text(classification,"summary",600);
        require(result.path("guardrail_reasons").isArray() && evidence.path("blockers").isArray()
                && evidence.path("findings").isArray() && evidence.path("missing_information").isArray());
        if (action.equals(permitted)) {
            Set<String> citedTools = new HashSet<>();
            refs.forEach(id -> citedTools.add(factTools.get(id)));
            Set<String> required = switch (request.category()) {
                case DELAYED_SHIPMENT -> Set.of("shipments","shipment_events");
                case DELIVERED_NOT_RECEIVED -> Set.of("shipments","shipment_events","delivery_evidence");
                case INCORRECT_OR_DAMAGED_PRODUCT -> Set.of("items","shipments");
            };
            require(source.equals("GROQ") && complete && citedTools.containsAll(required)
                    && chunks.stream().anyMatch(id -> request.category().name().equals(categories.get(id)))
                    && result.path("guardrail_reasons").isEmpty() && evidence.path("blockers").isEmpty());
            equal(classification,"category",request.category().name());
        }

        JsonNode trace = result.path("trace");
        require(trace.isArray() && trace.size() == 4);
        int total = 0;
        for (int i=0;i<4;i++) {
            JsonNode stage = trace.get(i);
            equal(stage,"agent",STAGES.get(i));
            String status = text(stage,"status",20);
            require(status.equals("COMPLETED") || (i==3 && status.equals("GUARDRAIL")));
            JsonNode calls = stage.path("llm_calls"), timing = stage.path("duration_ms");
            require(calls.isIntegralNumber() && timing.isIntegralNumber() && timing.asLong() >= 0);
            int n = calls.asInt();
            require(i==0 ? n==1 : i==3 ? n==0 || n==1 : n==0);
            total += n;
        }
        require(result.path("llm_calls").isIntegralNumber() && total==result.path("llm_calls").asInt());
        require(!source.equals("GROQ") || (total==2
                && trace.get(3).path("status").asText().equals("COMPLETED")
                && result.path("guardrail_reasons").isEmpty()));
        require(!source.equals("GUARDRAIL") || (action.equals("MANUAL_REVIEW")
                && !result.path("guardrail_reasons").isEmpty()
                && trace.get(3).path("status").asText().equals("GUARDRAIL")));

        // Reuse Day 4 JSONB columns; store enough for history, review and later evaluation.
        ObjectNode persisted = evidence.deepCopy();
        for (String key : List.of("model","classification","policies","guardrail_reasons","trace",
                "llm_calls","requires_human_approval","order_id","category"))
            persisted.set(key,result.get(key));
        persisted.put("snapshot_origin","SPRING_AUTHORIZED_ORDER");
        return new Validated(persisted,rec.deepCopy());
    }
    private static boolean has(Set<String> ids,Map<String,String> tools,Map<String,String> sources,
                               String tool,UUID source) {
        return ids.stream().anyMatch(id -> tool.equals(tools.get(id)) && source.toString().equals(sources.get(id)));
    }

    /** Check group coherence against the actual shipment, not just self-consistent upstream IDs. */
    private static boolean coherent(ExceptionCategory category, ShipmentResponse shipment, Instant asOf,
                                    Set<String> ids, Map<String,String> tools, Map<String,String> sources) {
        if (!has(ids,tools,sources,"shipments",shipment.id())) return false;
        boolean delivered=shipment.status()==ShipmentStatus.DELIVERED && shipment.deliveredAt()!=null
                && !shipment.deliveredAt().isAfter(asOf);
        if (category==ExceptionCategory.INCORRECT_OR_DAMAGED_PRODUCT) return delivered;
        Optional<EventResponse> latest=shipment.events().stream().max(Comparator.comparing(EventResponse::occurredAt)
                .thenComparing(e -> e.id().toString()));
        if (latest.isEmpty() || latest.get().occurredAt().isAfter(asOf)
                || !has(ids,tools,sources,"shipment_events",latest.get().id())) return false;
        if (category==ExceptionCategory.DELAYED_SHIPMENT)
            return shipment.status()!=ShipmentStatus.DELIVERED && shipment.deliveredAt()==null
                    && shipment.expectedDeliveryAt()!=null && shipment.expectedDeliveryAt().isBefore(asOf)
                    && shipment.events().stream().noneMatch(e -> e.eventType()==ShipmentStatus.DELIVERED);
        return delivered && shipment.deliveryEvidence()!=null && !shipment.deliveryEvidence().isBlank()
                && shipment.events().stream().anyMatch(e -> e.eventType()==ShipmentStatus.DELIVERED)
                && has(ids,tools,sources,"delivery_evidence",shipment.id());
    }
    private static Set<String> strings(JsonNode n,int max) {
        require(n.isArray() && n.size()<=max);
        var set = new HashSet<String>();
        for (JsonNode value : n) {
            require(value.isTextual() && !value.asText().isBlank() && value.asText().length()<=100);
            set.add(value.asText());
        }
        return set;
    }
    private static String text(JsonNode n,String field,int max) {
        JsonNode v=n.path(field);
        require(v.isTextual() && !v.asText().isBlank() && v.asText().length()<=max);
        return v.asText();
    }
    private static String uuid(JsonNode n,String field) {
        String value=text(n,field,36);
        try { require(UUID.fromString(value).toString().equals(value)); }
        catch (IllegalArgumentException ex) { throw new AiFailure("AI_RESPONSE_INVALID"); }
        return value;
    }
    private static void equal(JsonNode n,String field,String value) { require(value.equals(n.path(field).asText())); }
    private static void require(boolean condition) { if (!condition) throw new AiFailure("AI_RESPONSE_INVALID"); }
}
