CREATE TABLE ai.policy_documents (
    id UUID PRIMARY KEY,
    code VARCHAR(64) NOT NULL CHECK (code ~ '^[A-Z][A-Z0-9_-]*$'),
    version INTEGER NOT NULL CHECK (version > 0),
    title VARCHAR(200) NOT NULL CHECK (length(btrim(title)) > 0),
    category VARCHAR(40) NOT NULL CHECK (category IN ('GENERAL','DELAYED_SHIPMENT','DELIVERED_NOT_RECEIVED','INCORRECT_OR_DAMAGED_PRODUCT')),
    content TEXT NOT NULL CHECK (length(content) BETWEEN 1 AND 50000),
    content_sha256 CHAR(64) NOT NULL,
    embedding_model VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    UNIQUE (code, version)
);

CREATE TABLE ai.policy_chunks (
    id UUID PRIMARY KEY,
    policy_id UUID NOT NULL REFERENCES ai.policy_documents(id),
    chunk_index INTEGER NOT NULL CHECK (chunk_index >= 0),
    text TEXT NOT NULL CHECK (length(text) BETWEEN 1 AND 1000),
    embedding JSONB NOT NULL CHECK (
        CASE WHEN jsonb_typeof(embedding) = 'array' THEN jsonb_array_length(embedding) = 384 ELSE FALSE END
    ),
    UNIQUE (policy_id, chunk_index)
);
