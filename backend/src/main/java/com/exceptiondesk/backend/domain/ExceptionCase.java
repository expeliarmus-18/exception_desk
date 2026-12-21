package com.exceptiondesk.backend.domain;

import jakarta.persistence.*;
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
