CREATE TABLE business.orders (
    id UUID PRIMARY KEY,
    order_number VARCHAR(40) NOT NULL UNIQUE,
    customer_reference VARCHAR(80) NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PLACED','SHIPPED','DELIVERED','CANCELLED')),
    currency VARCHAR(3) NOT NULL CHECK (currency ~ '^[A-Z]{3}$'),
    placed_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE business.order_items (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES business.orders(id),
    sku VARCHAR(64) NOT NULL,
    product_name VARCHAR(160) NOT NULL,
    quantity INTEGER NOT NULL CHECK (quantity > 0),
    unit_price NUMERIC(12,2) NOT NULL CHECK (unit_price >= 0),
    UNIQUE (order_id, sku)
);

CREATE TABLE business.shipments (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES business.orders(id),
    tracking_number VARCHAR(64) NOT NULL UNIQUE,
    carrier VARCHAR(80) NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING','IN_TRANSIT','DELIVERED','EXCEPTION')),
    expected_delivery_at TIMESTAMP WITH TIME ZONE NOT NULL,
    delivered_at TIMESTAMP WITH TIME ZONE,
    delivery_evidence VARCHAR(1000),
    CHECK ((status = 'DELIVERED') = (delivered_at IS NOT NULL))
);
CREATE INDEX shipments_order_idx ON business.shipments(order_id);

CREATE TABLE business.shipment_events (
    id UUID PRIMARY KEY,
    shipment_id UUID NOT NULL REFERENCES business.shipments(id),
    event_type VARCHAR(20) NOT NULL CHECK (event_type IN ('PENDING','IN_TRANSIT','DELIVERED','EXCEPTION')),
    description VARCHAR(500) NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL
);
CREATE INDEX shipment_events_history_idx ON business.shipment_events(shipment_id, occurred_at, id);

CREATE TABLE business.exception_cases (
    id UUID PRIMARY KEY,
    order_id UUID NOT NULL REFERENCES business.orders(id),
    category VARCHAR(40) NOT NULL CHECK (category IN ('DELAYED_SHIPMENT','DELIVERED_NOT_RECEIVED','INCORRECT_OR_DAMAGED_PRODUCT')),
    description VARCHAR(2000) NOT NULL CHECK (length(btrim(description)) > 0),
    status VARCHAR(32) NOT NULL CHECK (status IN ('OPEN','INVESTIGATING','INVESTIGATION_FAILED','RECOMMENDATION_READY','PENDING_APPROVAL','RESOLVED','REJECTED')),
    created_by UUID NOT NULL REFERENCES business.app_users(id),
    assigned_to UUID REFERENCES business.app_users(id),
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP WITH TIME ZONE NOT NULL,
    version BIGINT NOT NULL DEFAULT 0 CHECK (version >= 0)
);
CREATE INDEX exception_cases_order_idx ON business.exception_cases(order_id);
CREATE INDEX exception_cases_creator_idx ON business.exception_cases(created_by, created_at);
CREATE INDEX exception_cases_assignee_idx ON business.exception_cases(assigned_to, created_at);
