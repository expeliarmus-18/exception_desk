package com.exceptiondesk.backend.repository;

import com.exceptiondesk.backend.entity.Shipment;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.UUID;

public interface ShipmentRepository extends JpaRepository<Shipment, UUID> {
    List<Shipment> findByOrderIdOrderByTrackingNumberAsc(UUID orderId);
}
