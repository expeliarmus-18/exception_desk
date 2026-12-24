package com.exceptiondesk.backend.dto;

import com.exceptiondesk.backend.entity.BusinessOrder;
import com.exceptiondesk.backend.entity.ExceptionCase;
import com.exceptiondesk.backend.entity.OrderItem;
import com.exceptiondesk.backend.entity.ShipmentEvent;
import com.exceptiondesk.backend.enums.CaseStatus;
import com.exceptiondesk.backend.enums.ExceptionCategory;
import com.exceptiondesk.backend.enums.OrderStatus;
import com.exceptiondesk.backend.enums.ShipmentStatus;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import org.springframework.data.domain.Page;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

public final class BusinessDtos {
    private BusinessDtos() {}

    public record PageResponse<T>(List<T> items, int page, int size, long totalElements, int totalPages) {
        public static <T> PageResponse<T> from(Page<T> data) {
            return new PageResponse<>(data.getContent(), data.getNumber(), data.getSize(),
                    data.getTotalElements(), data.getTotalPages());
        }
    }

    public record OrderSummary(UUID id, String orderNumber, String customerReference, OrderStatus status,
                               String currency, Instant placedAt) {
        public static OrderSummary from(BusinessOrder o) {
            return new OrderSummary(o.getId(), o.getOrderNumber(), o.getCustomerReference(),
                    o.getStatus(), o.getCurrency(), o.getPlacedAt());
        }
    }

    public record ItemResponse(UUID id, String sku, String productName, int quantity, BigDecimal unitPrice) {
        public static ItemResponse from(OrderItem i) {
            return new ItemResponse(i.getId(), i.getSku(), i.getProductName(), i.getQuantity(), i.getUnitPrice());
        }
    }

    public record EventResponse(UUID id, ShipmentStatus eventType, String description, Instant occurredAt) {
        public static EventResponse from(ShipmentEvent e) {
            return new EventResponse(e.getId(), e.getEventType(), e.getDescription(), e.getOccurredAt());
        }
    }

    public record ShipmentResponse(UUID id, String trackingNumber, String carrier, ShipmentStatus status,
                                   Instant expectedDeliveryAt, Instant deliveredAt, String deliveryEvidence,
                                   List<EventResponse> events) {}

    public record OrderDetail(OrderSummary order, List<ItemResponse> items, List<ShipmentResponse> shipments,
                              BigDecimal totalAmount) {}

    public record CreateCaseRequest(@NotNull UUID orderId, @NotNull ExceptionCategory category,
                                    @NotBlank @Size(max = 2000) String description) {}

    public record CaseResponse(UUID id, UUID orderId, ExceptionCategory category, String description,
                               CaseStatus status, UUID createdBy, UUID assignedTo, Instant createdAt,
                               Instant updatedAt, long version) {
        public static CaseResponse from(ExceptionCase c) {
            return new CaseResponse(c.getId(), c.getOrderId(), c.getCategory(), c.getDescription(),
                    c.getStatus(), c.getCreatedBy(), c.getAssignedTo(), c.getCreatedAt(), c.getUpdatedAt(),
                    c.getVersion());
        }
    }
}
