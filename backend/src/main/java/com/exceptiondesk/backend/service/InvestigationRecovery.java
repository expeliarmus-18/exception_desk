package com.exceptiondesk.backend.service;

import com.exceptiondesk.backend.repository.WorkflowStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class InvestigationRecovery {
    private static final Logger log=LoggerFactory.getLogger(InvestigationRecovery.class);
    private final WorkflowStore store;
    private final InvestigationTransactions transactions;
    public InvestigationRecovery(WorkflowStore store, InvestigationTransactions transactions) {
        this.store=store; this.transactions=transactions;
    }

    @Scheduled(fixedDelayString="${app.ai.recovery-delay-ms:30000}", initialDelayString="${app.ai.recovery-delay-ms:30000}")
    public void recoverExpired() {
        for (var attempt:store.expiredAttempts()) {
            try { transactions.recover(attempt.caseId(),attempt.investigationId()); }
            catch (RuntimeException e) { log.warn("Investigation recovery failed for {}",attempt.investigationId()); }
        }
    }
}
