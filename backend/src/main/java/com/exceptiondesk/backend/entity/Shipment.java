package com.exceptiondesk.backend.entity;

import com.exceptiondesk.backend.enums.ShipmentStatus;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shipments", schema = "business")
public class Shipment {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @Column(name = "tracking_number", nullable = false, unique = true, length = 64)
    private String trackingNumber;

    @Column(nullable = false, length = 80)
    private String carrier;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ShipmentStatus status;

    @Column(name = "expected_delivery_at", nullable = false)
    private Instant expectedDeliveryAt;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "delivery_evidence", length = 1000)
    private String deliveryEvidence;

    protected Shipment() {}

    public UUID getId() { return id; }
    public UUID getOrderId() { return orderId; }
    public String getTrackingNumber() { return trackingNumber; }
    public String getCarrier() { return carrier; }
    public ShipmentStatus getStatus() { return status; }
    public Instant getExpectedDeliveryAt() { return expectedDeliveryAt; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public String getDeliveryEvidence() { return deliveryEvidence; }
}
