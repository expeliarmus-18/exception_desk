package com.exceptiondesk.backend.service;

import com.exceptiondesk.backend.dto.BusinessDtos.*;
import com.exceptiondesk.backend.dto.WorkflowDtos.*;
import com.exceptiondesk.backend.entity.ExceptionCase;
import com.exceptiondesk.backend.enums.UserRole;
import com.exceptiondesk.backend.enums.CaseStatus;
import com.exceptiondesk.backend.integration.ai.AiInvestigationRequest;
import com.exceptiondesk.backend.integration.ai.AiResponseValidator.Validated;
import com.exceptiondesk.backend.repository.ExceptionCaseRepository;
import com.exceptiondesk.backend.repository.WorkflowStore;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

/** Short transactions only. The coordinator invokes FastAPI between these methods. */
@Service
public class InvestigationTransactions {
    private final ExceptionCaseRepository cases;
    private final WorkflowStore store;
    private final IdempotencyService keys;
    private final BusinessService business;
    private final ObjectMapper mapper;

    public InvestigationTransactions(ExceptionCaseRepository cases, WorkflowStore store,
                                     IdempotencyService keys, BusinessService business, ObjectMapper mapper) {
        this.cases=cases; this.store=store; this.keys=keys; this.business=business; this.mapper=mapper;
    }

    public record Start(AiInvestigationRequest request, WorkflowResult replay) {}

    @Transactional
    public Start start(UUID caseId, UUID actor, UserRole role, String key, StartRequest request, int timeoutSeconds) {
        if (role!=UserRole.ANALYST) throw new AccessDeniedException("Only analysts investigate");
        ExceptionCase c=lock(caseId);
        if (!actor.equals(c.getCreatedBy()) && !actor.equals(c.getAssignedTo())) throw notFound();
        if (!actor.equals(c.getAssignedTo())) throw new AccessDeniedException("Only the assigned analyst may act");

        var reservation=keys.reserveRemote(actor,key,"investigate:"+caseId,request);
        if (!reservation.created()) {
            if (reservation.response()!=null)
                return new Start(null,keys.readResponse(reservation.response(),WorkflowResult.class));
            if (reservation.investigationId()!=null && store.expired(reservation.investigationId())) {
                return new Start(null,finishLocked(c,reservation.investigationId(),null,"AI_ATTEMPT_EXPIRED"));
            }
            throw conflict("Investigation is in progress; retry the same key later");
        }

        c.checkVersion(request.expectedVersion());
        CaseStatus before=c.getStatus();
        c.startInvestigation();
        // The case lock serializes requests; optimistic version also guards other workflow writes.
        cases.saveAndFlush(c);
        OrderDetail snapshot=minimize(business.order(c.getOrderId()));
        UUID attempt=store.startRemote(caseId,actor,Instant.now().plusSeconds(timeoutSeconds+30L));
        keys.bindRemote(actor,key,attempt);
        store.audit(caseId,actor,attempt,"INVESTIGATION_STARTED",before,c.getStatus(),Map.of("provider","GROQ"));
        return new Start(new AiInvestigationRequest(attempt,caseId,c.getOrderId(),c.getCategory(),
                c.getDescription(),snapshot),null);
    }

    @Transactional
    public WorkflowResult finish(UUID caseId, UUID attempt, Validated result, String error) {
        return finishLocked(lock(caseId),attempt,result,error);
    }

    @Transactional
    public void recover(UUID caseId, UUID attempt) {
        ExceptionCase c=lock(caseId);
        var row=store.get(caseId,attempt);
        if ("RUNNING".equals(row.status()) && store.expired(attempt))
            finishLocked(c,attempt,null,"AI_ATTEMPT_EXPIRED");
    }

    private WorkflowResult finishLocked(ExceptionCase c, UUID attempt, Validated result, String error) {
        var row=store.get(c.getId(),attempt);
        // If a recovery transaction already won, never overwrite its terminal result.
        if (!"RUNNING".equals(row.status())) return keys.remoteResponse(attempt,WorkflowResult.class);
        var latest=store.latest(c.getId()).orElseThrow();
        if (!latest.id().equals(attempt) || c.getStatus()!=CaseStatus.INVESTIGATING
                || !row.requestedBy().equals(c.getAssignedTo()) || !"GROQ".equals(row.provider()))
            throw conflict("Investigation is no longer current");
        if (store.expired(attempt)) { result=null; error="AI_ATTEMPT_EXPIRED"; }
        if (result!=null && error==null) {
            store.complete(attempt,result.evidence(),result.recommendation());
            c.investigationSucceeded();
            cases.saveAndFlush(c);
            store.audit(c.getId(),row.requestedBy(),attempt,"INVESTIGATION_COMPLETED",
                    CaseStatus.INVESTIGATING,c.getStatus(),Map.of("provider","GROQ"));
        } else {
            String code=error==null ? "AI_RESPONSE_INVALID" : error;
            var detail=mapper.createObjectNode();
            detail.put("source","AI_SERVICE_FAILURE");
            detail.put("errorCode",code);
            store.fail(attempt,code,detail);
            c.investigationFailed();
            cases.saveAndFlush(c);
            store.audit(c.getId(),row.requestedBy(),attempt,"INVESTIGATION_FAILED",
                    CaseStatus.INVESTIGATING,c.getStatus(),Map.of("errorCode",code));
        }
        WorkflowResult outcome=new WorkflowResult(CaseResponse.from(c),store.get(c.getId(),attempt));
        keys.finishRemote(attempt,outcome);
        return outcome;
    }

    private ExceptionCase lock(UUID id) { return cases.findLockedById(id).orElseThrow(InvestigationTransactions::notFound); }
    private static ResponseStatusException notFound() { return new ResponseStatusException(HttpStatus.NOT_FOUND,"Case not found"); }
    private static ResponseStatusException conflict(String text) { return new ResponseStatusException(HttpStatus.CONFLICT,text); }

    /** Pass only the order linked to the case, and omit proof contents, external identifiers and event free text. */
    private static OrderDetail minimize(OrderDetail detail) {
        if (detail.items().size()>20 || detail.shipments().size()>5
                || detail.shipments().stream().anyMatch(s -> s.events().size()>25))
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,"Order exceeds AI snapshot limits");
        var order=detail.order();
        var safeOrder=new OrderSummary(order.id(),order.orderNumber(),"",order.status(),order.currency(),order.placedAt());
        var safeShipments=detail.shipments().stream().map(s -> new ShipmentResponse(s.id(),"","",s.status(),
                s.expectedDeliveryAt(),s.deliveredAt(),s.deliveryEvidence()!=null && !s.deliveryEvidence().isBlank()
                        ? "PRESENT" : null,
                s.events().stream().map(e -> new EventResponse(e.id(),e.eventType(),"",e.occurredAt())).toList())).toList();
        return new OrderDetail(safeOrder,detail.items(),safeShipments,detail.totalAmount());
    }
}
