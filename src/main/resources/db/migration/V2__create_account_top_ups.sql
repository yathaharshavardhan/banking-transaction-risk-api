CREATE TABLE account_top_ups (
    id BIGSERIAL PRIMARY KEY,
    reference_id UUID NOT NULL UNIQUE,
    account_id BIGINT NOT NULL REFERENCES accounts(id),
    amount NUMERIC(15,2) NOT NULL CHECK (amount > 0),
    balance_after NUMERIC(15,2) NOT NULL CHECK (balance_after >= amount),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE INDEX account_top_ups_history_idx ON account_top_ups (account_id, created_at DESC, id DESC);
