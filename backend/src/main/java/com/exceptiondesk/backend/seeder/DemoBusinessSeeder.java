package com.exceptiondesk.backend.seeder;

import com.exceptiondesk.backend.entity.Shipment;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

/** Synthetic data only; existing records are never overwritten. Not enabled by default. */
@Component
@ConditionalOnProperty(name = "app.demo.business-enabled", havingValue = "true")
public class DemoBusinessSeeder implements ApplicationRunner {
    private final JdbcTemplate jdbc;
    public DemoBusinessSeeder(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private static UUID id(String key) {
        return UUID.nameUUIDFromBytes(("exceptiondesk-demo-v1:" + key).getBytes(StandardCharsets.UTF_8));
    }
    private static Timestamp timestamp(Instant instant) {
        return instant == null ? null : Timestamp.from(instant);
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Instant now = Instant.now();
        seed("001", "DEMO-CUSTOMER-001", "SHIPPED", "IN_TRANSIT", "SKU-HEADSET", "Wireless headset",
                1, "2499.00", now.minus(7, ChronoUnit.DAYS), now.minus(2, ChronoUnit.DAYS),
                null, null, "Carrier reports a sorting-hub delay; delivery still pending.");
        seed("002", "DEMO-CUSTOMER-002", "DELIVERED", "DELIVERED", "SKU-KEYBOARD", "Mechanical keyboard",
                1, "3499.00", now.minus(6, ChronoUnit.DAYS), now.minus(1, ChronoUnit.DAYS),
                now.minus(2, ChronoUnit.DAYS), "Synthetic carrier scan: left at reception; no recipient signature.",
                "Carrier marked delivered at reception.");
        seed("003", "DEMO-CUSTOMER-003", "DELIVERED", "DELIVERED", "SKU-MUG", "Insulated travel mug",
                2, "599.00", now.minus(5, ChronoUnit.DAYS), now.minus(1, ChronoUnit.DAYS),
                now.minus(1, ChronoUnit.DAYS), "Synthetic carrier scan: package handed to recipient.",
                "Package delivered; product condition not verified by carrier.");
    }

    private void seed(String suffix, String customer, String orderStatus, String shipmentStatus,
                      String sku, String product, int quantity, String price, Instant placed,
                      Instant expected, Instant delivered, String evidence, String latestEvent) {
        UUID order = id("order-" + suffix);
        UUID shipment = id("shipment-" + suffix);
        jdbc.update("""
                INSERT INTO business.orders (id, order_number, customer_reference, status, currency, placed_at)
                VALUES (?, ?, ?, ?, 'INR', ?) ON CONFLICT (id) DO NOTHING
                """, order, "ED-DEMO-" + suffix, customer, orderStatus, timestamp(placed));
        jdbc.update("""
                INSERT INTO business.order_items (id, order_id, sku, product_name, quantity, unit_price)
                VALUES (?, ?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING
                """, id("item-" + suffix), order, sku, product, quantity, new BigDecimal(price));
        jdbc.update("""
                INSERT INTO business.shipments
                    (id, order_id, tracking_number, carrier, status, expected_delivery_at, delivered_at, delivery_evidence)
                VALUES (?, ?, ?, 'Demo Parcel', ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING
                """, shipment, order, "ED-TRACK-" + suffix, shipmentStatus, timestamp(expected),
                timestamp(delivered), evidence);
        event(id("accepted-" + suffix), shipment, "PENDING", "Shipment created.", placed);
        event(id("transit-" + suffix), shipment, "IN_TRANSIT", "Package accepted by synthetic carrier.",
                placed.plus(1, ChronoUnit.DAYS));
        event(id("latest-" + suffix), shipment, shipmentStatus, latestEvent,
                delivered == null ? expected.plus(1, ChronoUnit.DAYS) : delivered);
    }

    private void event(UUID id, UUID shipment, String type, String description, Instant occurredAt) {
        jdbc.update("""
                INSERT INTO business.shipment_events (id, shipment_id, event_type, description, occurred_at)
                VALUES (?, ?, ?, ?, ?) ON CONFLICT (id) DO NOTHING
                """, id, shipment, type, description, timestamp(occurredAt));
    }
}
