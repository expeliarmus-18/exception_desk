CREATE TABLE business.app_users (
    id UUID PRIMARY KEY,
    email VARCHAR(254) NOT NULL UNIQUE,
    password_hash VARCHAR(100) NOT NULL,
    role VARCHAR(16) NOT NULL,
    active BOOLEAN NOT NULL DEFAULT TRUE,
    created_at TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT app_users_email_normalized CHECK (email = lower(btrim(email)) AND length(email) > 0),
    CONSTRAINT app_users_role_valid CHECK (role IN ('ADMIN', 'ANALYST', 'MANAGER'))
);
