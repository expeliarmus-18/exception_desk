package com.exceptiondesk.backend.service;

import com.exceptiondesk.backend.entity.BusinessOrder;
import com.exceptiondesk.backend.entity.ExceptionCase;
import com.exceptiondesk.backend.entity.Shipment;
import com.exceptiondesk.backend.entity.ShipmentEvent;
import com.exceptiondesk.backend.repository.BusinessOrderRepository;
import com.exceptiondesk.backend.repository.ExceptionCaseRepository;
import com.exceptiondesk.backend.repository.OrderItemRepository;
import com.exceptiondesk.backend.repository.ShipmentEventRepository;
import com.exceptiondesk.backend.repository.ShipmentRepository;
import com.exceptiondesk.backend.repository.WorkflowStore;

import com.exceptiondesk.backend.enums.UserRole;
import com.exceptiondesk.backend.dto.BusinessDtos.*;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class BusinessService {
    private final BusinessOrderRepository orders;
    private final OrderItemRepository items;
    private final ShipmentRepository shipments;
    private final ShipmentEventRepository events;
    private final ExceptionCaseRepository cases;
    private final IdempotencyService idempotency;
    private final WorkflowStore workflowStore;

    public BusinessService(BusinessOrderRepository orders, OrderItemRepository items, ShipmentRepository shipments,
                           ShipmentEventRepository events, ExceptionCaseRepository cases,
                           IdempotencyService idempotency, WorkflowStore workflowStore) {
        this.orders = orders;
        this.items = items;
        this.shipments = shipments;
        this.events = events;
        this.cases = cases;
        this.idempotency = idempotency;
        this.workflowStore = workflowStore;
    }

    private static PageRequest page(int page, int size, String sortField) {
        if (page < 0 || size < 1 || size > 100)
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "page must be nonnegative and size must be 1–100");
        return PageRequest.of(page, size, Sort.by(Sort.Order.desc(sortField), Sort.Order.asc("id")));
    }

    @Transactional(readOnly = true)
    public PageResponse<OrderSummary> orders(int page, int size) {
        return PageResponse.from(orders.findAll(page(page, size, "placedAt")).map(OrderSummary::from));
    }

    @Transactional(readOnly = true)
    public OrderDetail order(UUID id) {
        BusinessOrder order = orders.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found"));
        List<ItemResponse> itemDtos = items.findByOrderIdOrderBySkuAsc(id).stream().map(ItemResponse::from).toList();
        List<Shipment> orderShipments = shipments.findByOrderIdOrderByTrackingNumberAsc(id);
        Map<UUID, List<ShipmentEvent>> byShipment = orderShipments.isEmpty() ? Map.of() :
                events.findByShipmentIdInOrderByOccurredAtAscIdAsc(orderShipments.stream().map(Shipment::getId).toList())
                        .stream().collect(Collectors.groupingBy(ShipmentEvent::getShipmentId));
        List<ShipmentResponse> shipmentDtos = orderShipments.stream().map(s -> new ShipmentResponse(
                s.getId(), s.getTrackingNumber(), s.getCarrier(), s.getStatus(), s.getExpectedDeliveryAt(),
                s.getDeliveredAt(), s.getDeliveryEvidence(),
                byShipment.getOrDefault(s.getId(), List.of()).stream().map(EventResponse::from).toList())).toList();
        BigDecimal total = itemDtos.stream()
                .map(i -> i.unitPrice().multiply(BigDecimal.valueOf(i.quantity())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        return new OrderDetail(OrderSummary.from(order), itemDtos, shipmentDtos, total);
    }

    @Transactional
    public CaseResponse createCase(CreateCaseRequest request, UUID actor, UserRole role, String key) {
        if (role != UserRole.ANALYST) throw new AccessDeniedException("Only analysts create cases");
        return idempotency.execute(actor, key, "create-case", request, CaseResponse.class, () -> {
            if (!orders.existsById(request.orderId()))
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found");
            ExceptionCase created = cases.saveAndFlush(ExceptionCase.open(
                    request.orderId(), request.category(), request.description(), actor));
            workflowStore.audit(created.getId(), actor, null, "CASE_CREATED", null, created.getStatus(), Map.of());
            return CaseResponse.from(created);
        });
    }

    @Transactional(readOnly = true)
    public PageResponse<CaseResponse> cases(UUID actor, UserRole role, int page, int size) {
        var pagination = page(page, size, "createdAt");
        var data = role == UserRole.ANALYST ? cases.findByCreatedByOrAssignedTo(actor, actor, pagination)
                : cases.findAll(pagination);
        return PageResponse.from(data.map(CaseResponse::from));
    }

    @Transactional(readOnly = true)
    public CaseResponse caseById(UUID id, UUID actor, UserRole role) {
        ExceptionCase c = cases.findById(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found"));
        if (role == UserRole.ANALYST && !actor.equals(c.getCreatedBy()) && !actor.equals(c.getAssignedTo())) {
            // Match a genuinely absent ID so strangers cannot enumerate other analysts' cases.
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Case not found");
        }
        return CaseResponse.from(c);
    }
}
