-- local-setup only: per-user sign-in. The business tables in schema.sql stay exactly as in the
-- deployed version; credentials live in this separate table, keyed by email.
--   role CUSTOMER: email must match customers.email
--   role STAFF:    operations desk user; no customers row
CREATE TABLE IF NOT EXISTS user_credentials (
    credential_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,

    email VARCHAR(150) UNIQUE NOT NULL,

    password_hash VARCHAR(100) NOT NULL,

    role VARCHAR(20) NOT NULL,

    full_name VARCHAR(100),

    active BOOLEAN DEFAULT TRUE,

    created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_credential_role
        CHECK (role IN ('CUSTOMER', 'STAFF'))
);
