package com.exceptiondesk.backend.repository;

import com.exceptiondesk.backend.entity.ShipmentEvent;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface ShipmentEventRepository extends JpaRepository<ShipmentEvent, UUID> {
    List<ShipmentEvent> findByShipmentIdInOrderByOccurredAtAscIdAsc(Collection<UUID> shipmentIds);
}
