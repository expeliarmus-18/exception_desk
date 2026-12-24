package com.exceptiondesk.backend.entity;

import com.exceptiondesk.backend.enums.OrderStatus;

import jakarta.persistence.*;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "orders", schema = "business")
public class BusinessOrder {
    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    private UUID id;

    @Column(name = "order_number", nullable = false, unique = true, length = 40)
    private String orderNumber;

    @Column(name = "customer_reference", nullable = false, length = 80)
    private String customerReference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private OrderStatus status;

    @Column(nullable = false, length = 3)
    private String currency;

    @Column(name = "placed_at", nullable = false)
    private Instant placedAt;

    protected BusinessOrder() {}

    public UUID getId() { return id; }
    public String getOrderNumber() { return orderNumber; }
    public String getCustomerReference() { return customerReference; }
    public OrderStatus getStatus() { return status; }
    public String getCurrency() { return currency; }
    public Instant getPlacedAt() { return placedAt; }
}
