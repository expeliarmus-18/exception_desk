package com.exceptiondesk.backend.entity;

import com.exceptiondesk.backend.enums.CaseStatus;
import com.exceptiondesk.backend.enums.ExceptionCategory;

import jakarta.persistence.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "exception_cases", schema = "business")
public class ExceptionCase {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "order_id", nullable = false, updatable = false)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40, updatable = false)
    private ExceptionCategory category;

    @Column(nullable = false, length = 2000, updatable = false)
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private CaseStatus status;

    @Column(name = "created_by", nullable = false, updatable = false)
    private UUID createdBy;

    @Column(name = "assigned_to")
    private UUID assignedTo;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Version
    @Column(nullable = false)
    private long version;

    protected ExceptionCase() {}

    public static ExceptionCase open(UUID orderId, ExceptionCategory category, String description, UUID creatorId) {
        ExceptionCase c = new ExceptionCase();
        c.orderId = orderId;
        c.category = category;
        c.description = description.strip();
        c.status = CaseStatus.OPEN;
        c.createdBy = creatorId;
        c.createdAt = Instant.now();
        c.updatedAt = c.createdAt;
        return c;
    }

    public void assign(UUID analystId) {
        requireStatus(CaseStatus.OPEN, CaseStatus.REJECTED, CaseStatus.INVESTIGATION_FAILED);
        if (analystId.equals(assignedTo)) conflict("Case is already assigned to this analyst");
        assignedTo = analystId;
        updatedAt = Instant.now();
    }

    public void startInvestigation() {
        requireStatus(CaseStatus.OPEN, CaseStatus.REJECTED, CaseStatus.INVESTIGATION_FAILED);
        if (assignedTo == null) conflict("Assign the case before investigation");
        changeStatus(CaseStatus.INVESTIGATING);
    }

    public void investigationSucceeded() {
        requireStatus(CaseStatus.INVESTIGATING);
        changeStatus(CaseStatus.RECOMMENDATION_READY);
    }

    public void investigationFailed() {
        requireStatus(CaseStatus.INVESTIGATING);
        changeStatus(CaseStatus.INVESTIGATION_FAILED);
    }

    public void submitRecommendation() {
        requireStatus(CaseStatus.RECOMMENDATION_READY);
        changeStatus(CaseStatus.PENDING_APPROVAL);
    }

    public void decide(boolean approved) {
        requireStatus(CaseStatus.PENDING_APPROVAL);
        changeStatus(approved ? CaseStatus.RESOLVED : CaseStatus.REJECTED);
    }

    public void checkVersion(long expected) {
        if (version != expected) conflict("Case version changed; refresh the case before retrying");
    }

    private void changeStatus(CaseStatus next) {
        status = next;
        updatedAt = Instant.now();
    }

    private void requireStatus(CaseStatus... allowed) {
        for (CaseStatus value : allowed) if (status == value) return;
        conflict("Operation is not permitted in the current case status");
    }

    private static void conflict(String message) {
        throw new ResponseStatusException(HttpStatus.CONFLICT, message);
    }

    public UUID getId() { return id; }
    public UUID getOrderId() { return orderId; }
    public ExceptionCategory getCategory() { return category; }
    public String getDescription() { return description; }
    public CaseStatus getStatus() { return status; }
    public UUID getCreatedBy() { return createdBy; }
    public UUID getAssignedTo() { return assignedTo; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
    public long getVersion() { return version; }
}
