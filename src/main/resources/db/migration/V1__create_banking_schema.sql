CREATE TABLE users (
    id BIGSERIAL PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    email VARCHAR(150) NOT NULL UNIQUE,
    password_hash VARCHAR(255) NOT NULL,
    role VARCHAR(20) NOT NULL CHECK (role IN ('CUSTOMER', 'ADMIN')),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE TABLE accounts (
    id BIGSERIAL PRIMARY KEY,
    account_number VARCHAR(20) NOT NULL UNIQUE,
    user_id BIGINT NOT NULL REFERENCES users(id),
    balance NUMERIC(15,2) NOT NULL CHECK (balance >= 0),
    status VARCHAR(20) NOT NULL CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED')),
    version BIGINT NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX accounts_user_id_idx ON accounts (user_id, id);

CREATE TABLE transactions (
    id BIGSERIAL PRIMARY KEY,
    reference_id VARCHAR(36) NOT NULL UNIQUE,
    source_account_id BIGINT NOT NULL REFERENCES accounts(id),
    target_account_id BIGINT NOT NULL REFERENCES accounts(id),
    amount NUMERIC(15,2) NOT NULL CHECK (amount > 0),
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'SUCCESS', 'FAILED', 'FLAGGED', 'BLOCKED')),
    description VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL,
    CHECK (source_account_id <> target_account_id)
);
CREATE INDEX transactions_source_created_idx ON transactions (source_account_id, created_at DESC);
CREATE INDEX transactions_target_created_idx ON transactions (target_account_id, created_at DESC);
CREATE INDEX transactions_beneficiary_idx ON transactions (source_account_id, target_account_id)
    WHERE status IN ('SUCCESS', 'FLAGGED');

CREATE TABLE risk_alerts (
    id BIGSERIAL PRIMARY KEY,
    transaction_id BIGINT NOT NULL UNIQUE REFERENCES transactions(id),
    risk_score INT NOT NULL CHECK (risk_score >= 0),
    risk_level VARCHAR(20) NOT NULL CHECK (risk_level IN ('LOW', 'MEDIUM', 'HIGH')),
    reason TEXT NOT NULL,
    review_status VARCHAR(20) NOT NULL CHECK (review_status IN ('PENDING_REVIEW', 'APPROVED', 'REJECTED')),
    created_at TIMESTAMPTZ NOT NULL
);
CREATE INDEX risk_alerts_created_idx ON risk_alerts (created_at DESC, id DESC);

CREATE SEQUENCE account_numbers AS BIGINT;
