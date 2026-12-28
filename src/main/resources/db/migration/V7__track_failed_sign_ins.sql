CREATE TABLE sign_in_failures (
    email_hash VARCHAR(64) PRIMARY KEY,
    failure_count INTEGER NOT NULL CHECK (failure_count > 0),
    window_start TIMESTAMPTZ NOT NULL,
    blocked_until TIMESTAMPTZ
);

CREATE INDEX sign_in_failures_window_idx ON sign_in_failures (window_start);
