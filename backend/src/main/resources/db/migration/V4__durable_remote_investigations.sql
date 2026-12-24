-- Existing Day 4 attempts and idempotency responses remain valid.
ALTER TABLE business.ai_investigations ADD COLUMN lease_expires_at TIMESTAMPTZ;
ALTER TABLE business.idempotency_records ADD COLUMN investigation_id UUID
    REFERENCES business.ai_investigations(id);
CREATE UNIQUE INDEX idempotency_investigation_unique
    ON business.idempotency_records(investigation_id) WHERE investigation_id IS NOT NULL;
CREATE INDEX remote_investigation_expiry_idx
    ON business.ai_investigations(lease_expires_at) WHERE status='RUNNING' AND lease_expires_at IS NOT NULL;
