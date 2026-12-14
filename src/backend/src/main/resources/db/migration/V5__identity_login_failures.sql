CREATE TABLE identity_login_failure (
    failure_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    account_id UUID NOT NULL REFERENCES identity_account(account_id) ON DELETE CASCADE,
    failed_at_ms BIGINT NOT NULL
);

CREATE INDEX ix_identity_login_failure_account_time
    ON identity_login_failure (account_id, failed_at_ms DESC);
