package com.exceptiondesk.backend.entity;

import com.exceptiondesk.backend.enums.ShipmentStatus;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shipment_events", schema = "business")
public class ShipmentEvent {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "shipment_id", nullable = false)
    private UUID shipmentId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 20)
    private ShipmentStatus eventType;

    @Column(nullable = false, length = 500)
    private String description;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    protected ShipmentEvent() {}

    public UUID getId() { return id; }
    public UUID getShipmentId() { return shipmentId; }
    public ShipmentStatus getEventType() { return eventType; }
    public String getDescription() { return description; }
    public Instant getOccurredAt() { return occurredAt; }
}
