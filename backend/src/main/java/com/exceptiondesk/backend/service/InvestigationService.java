package com.exceptiondesk.backend.service;

import com.exceptiondesk.backend.dto.WorkflowDtos.*;
import com.exceptiondesk.backend.enums.UserRole;
import com.exceptiondesk.backend.integration.ai.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import java.util.UUID;

/** Deliberately not transactional: never hold a JDBC connection while waiting on the model. */
@Service
public class InvestigationService {
    private final InvestigationTransactions transactions;
    private final AiClient client;
    private final AiResponseValidator validator;
    private final WorkflowService legacy;
    private final boolean fixtureEnabled;

    public InvestigationService(InvestigationTransactions transactions, AiClient client, AiResponseValidator validator,
                                WorkflowService legacy, java.util.Optional<LocalMockInvestigator> fixture,
                                @Value("${app.workflow.mock-investigation-enabled:false}") boolean fixtureEnabled) {
        this.transactions=transactions; this.client=client; this.validator=validator;
        this.legacy=legacy; this.fixtureEnabled=fixtureEnabled && fixture.isPresent();
    }

    public WorkflowResult investigate(UUID caseId, UUID actor, UserRole role, String key, StartRequest request) {
        // Preserve Day 4 fixture tests only. Never fall back after a real upstream failure.
        if (fixtureEnabled) return legacy.investigateLocally(caseId,actor,role,key,request);
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Remote investigation must run outside a database transaction");
        client.requireConfigured();
        var started=transactions.start(caseId,actor,role,key,request,client.timeoutSeconds());
        if (started.replay()!=null) return started.replay();
        var input=started.request();
        AiResponseValidator.Validated result=null;
        String error=null;
        try {
            result=validator.validate(input,client.investigate(input));
        } catch (AiFailure failure) {
            error=failure.code();
        } catch (RuntimeException unexpected) {
            // Do not expose upstream response content or exception messages.
            error="AI_UPSTREAM_FAILURE";
        }
        // If this transaction fails, the durable lease allows scheduled recovery.
        return transactions.finish(caseId,input.investigationId(),result,error);
    }
}
