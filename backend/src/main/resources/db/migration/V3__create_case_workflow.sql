CREATE TABLE business.ai_investigations (
    id UUID PRIMARY KEY,
    case_id UUID NOT NULL REFERENCES business.exception_cases(id),
    attempt INTEGER NOT NULL CHECK (attempt > 0),
    requested_by UUID NOT NULL REFERENCES business.app_users(id),
    provider VARCHAR(32) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('RUNNING','SUCCEEDED','FAILED')),
    evidence JSONB,
    recommendation JSONB,
    error_code VARCHAR(80),
    started_at TIMESTAMP WITH TIME ZONE NOT NULL,
    finished_at TIMESTAMP WITH TIME ZONE,
    UNIQUE (case_id, attempt),
    UNIQUE (case_id, id),
    CHECK (finished_at IS NULL OR finished_at >= started_at),
    CHECK (
        (status = 'RUNNING' AND finished_at IS NULL AND recommendation IS NULL AND error_code IS NULL)
        OR (status = 'SUCCEEDED' AND finished_at IS NOT NULL AND recommendation IS NOT NULL
            AND evidence IS NOT NULL AND error_code IS NULL)
        OR (status = 'FAILED' AND finished_at IS NOT NULL AND recommendation IS NULL AND error_code IS NOT NULL)
    )
);

CREATE TABLE business.approvals (
    id UUID PRIMARY KEY,
    investigation_id UUID NOT NULL UNIQUE REFERENCES business.ai_investigations(id),
    decided_by UUID NOT NULL REFERENCES business.app_users(id),
    decision VARCHAR(12) NOT NULL CHECK (decision IN ('APPROVED','REJECTED')),
    reason VARCHAR(1000) NOT NULL CHECK (length(btrim(reason)) > 0),
    decided_at TIMESTAMP WITH TIME ZONE NOT NULL
);

CREATE TABLE business.audit_logs (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    case_id UUID NOT NULL REFERENCES business.exception_cases(id),
    actor_id UUID NOT NULL REFERENCES business.app_users(id),
    investigation_id UUID,
    action VARCHAR(40) NOT NULL,
    from_status VARCHAR(32),
    to_status VARCHAR(32) NOT NULL,
    details JSONB NOT NULL,
    occurred_at TIMESTAMP WITH TIME ZONE NOT NULL,
    FOREIGN KEY (case_id, investigation_id) REFERENCES business.ai_investigations(case_id, id)
);
CREATE INDEX audit_logs_case_idx ON business.audit_logs(case_id, id);

-- Day 3 did not record creation events; backfill only the known original creation facts.
INSERT INTO business.audit_logs(case_id, actor_id, action, to_status, details, occurred_at)
SELECT id, created_by, 'CASE_CREATED', 'OPEN', '{"source":"DAY3_BACKFILL"}'::jsonb, created_at
FROM business.exception_cases;

CREATE TABLE business.idempotency_records (
    actor_id UUID NOT NULL REFERENCES business.app_users(id),
    request_key VARCHAR(128) NOT NULL,
    request_hash VARCHAR(64) NOT NULL,
    response_json JSONB,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL DEFAULT now(),
    PRIMARY KEY (actor_id, request_key)
);
