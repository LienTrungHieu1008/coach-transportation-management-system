-- Consolidated P09 proposal for tests only; V9 requires maintainer approval.
ALTER TABLE booking
    ADD CONSTRAINT booking_trip_uk UNIQUE (booking_id, trip_id),
    ADD CONSTRAINT booking_boarding_uk UNIQUE (booking_id, trip_id, from_stop_id);
ALTER TABLE booking ADD CONSTRAINT booking_payment_snapshot_uk
    UNIQUE(booking_id, passenger_account_id, total_amount_vnd, expires_at);
CREATE TABLE payment_attempt (
    attempt_id UUID PRIMARY KEY,
    booking_id UUID NOT NULL REFERENCES booking(booking_id),
    passenger_account_id UUID NOT NULL REFERENCES identity_account(account_id),
    request_key UUID NOT NULL,
    reference TEXT NOT NULL UNIQUE,
    ordinal INTEGER NOT NULL CHECK (ordinal BETWEEN 1 AND 3),
    amount_vnd BIGINT NOT NULL CHECK (amount_vnd > 0 AND amount_vnd <= 9999999999),
    status TEXT NOT NULL CHECK (status IN ('Pending','Succeeded','Failed','Cancelled')),
    result_unknown BOOLEAN NOT NULL DEFAULT FALSE,
    created_at TIMESTAMPTZ NOT NULL,
    expires_at TIMESTAMPTZ NOT NULL CHECK (expires_at > created_at),
    ip_address TEXT NOT NULL,
    next_query_at TIMESTAMPTZ NOT NULL,
    claimed_until TIMESTAMPTZ,
    claim_token UUID,
    CHECK ((claim_token IS NULL) = (claimed_until IS NULL)),
    query_count INTEGER NOT NULL DEFAULT 0 CHECK (query_count >= 0),
    review_required BOOLEAN NOT NULL DEFAULT FALSE,
    UNIQUE(passenger_account_id, request_key),
    UNIQUE(booking_id, ordinal),
    UNIQUE(attempt_id, amount_vnd),
    FOREIGN KEY(booking_id, passenger_account_id, amount_vnd, expires_at)
        REFERENCES booking(booking_id, passenger_account_id, total_amount_vnd, expires_at)
);
CREATE UNIQUE INDEX payment_one_pending ON payment_attempt(booking_id) WHERE status = 'Pending';
CREATE INDEX payment_due_query ON payment_attempt(next_query_at) WHERE status = 'Pending';
CREATE TABLE payment_transaction (
    transaction_id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES payment_attempt(attempt_id),
    provider_transaction_id TEXT NOT NULL UNIQUE CHECK (provider_transaction_id ~ '^[1-9][0-9]{0,14}$'),
    amount_vnd BIGINT NOT NULL CHECK (amount_vnd > 0),
    paid_at TIMESTAMPTZ NOT NULL,
    verified_at TIMESTAMPTZ NOT NULL,
    FOREIGN KEY(attempt_id, amount_vnd) REFERENCES payment_attempt(attempt_id, amount_vnd)
);
CREATE TABLE payment_inbox (
    inbox_id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES payment_attempt(attempt_id),
    fingerprint TEXT NOT NULL UNIQUE,
    result_json TEXT NOT NULL,
    received_at TIMESTAMPTZ NOT NULL,
    processed_at TIMESTAMPTZ,
    next_retry_at TIMESTAMPTZ NOT NULL,
    retry_count INTEGER NOT NULL DEFAULT 0 CHECK (retry_count >= 0),
    last_error_code TEXT,
    claim_token UUID,
    claimed_until TIMESTAMPTZ,
    CHECK ((claim_token IS NULL) = (claimed_until IS NULL))
);
CREATE INDEX payment_unprocessed_inbox ON payment_inbox(next_retry_at, received_at) WHERE processed_at IS NULL;
ALTER TABLE booking ADD COLUMN fulfilled_by_transaction_id UUID UNIQUE REFERENCES payment_transaction(transaction_id);
CREATE TABLE ticket (
    ticket_id UUID PRIMARY KEY,
    booking_seat_id UUID NOT NULL UNIQUE REFERENCES booking_seat(booking_seat_id),
    booking_id UUID NOT NULL,
    trip_id UUID NOT NULL,
    physical_seat_id UUID NOT NULL,
    FOREIGN KEY (booking_seat_id, booking_id, physical_seat_id)
        REFERENCES booking_seat (booking_seat_id, booking_id, physical_seat_id),
    FOREIGN KEY (booking_id, trip_id) REFERENCES booking (booking_id, trip_id),
    UNIQUE (ticket_id, booking_id, trip_id),
    ticket_code TEXT NOT NULL CHECK (ticket_code ~ '^[A-Za-z0-9-]{1,64}$'),
    status TEXT NOT NULL CHECK (status IN ('Valid','CheckedIn','Cancelled')),
    issued_at TIMESTAMPTZ NOT NULL,
    checked_in_at TIMESTAMPTZ,
    checked_in_by_staff_id UUID REFERENCES identity_account(account_id),
    CHECK ((checked_in_at IS NULL) = (checked_in_by_staff_id IS NULL)),
    CHECK (status <> 'Valid' OR checked_in_at IS NULL),
    CHECK (status <> 'CheckedIn' OR checked_in_at IS NOT NULL),
    CHECK (checked_in_at IS NULL OR checked_in_at >= issued_at),
    UNIQUE(ticket_id, checked_in_by_staff_id, checked_in_at)
);
CREATE UNIQUE INDEX ticket_code_ci_uk ON ticket(upper(ticket_code));
CREATE TABLE ticket_check_in_audit (
    check_in_id UUID PRIMARY KEY,
    ticket_id UUID NOT NULL UNIQUE REFERENCES ticket(ticket_id),
    booking_id UUID NOT NULL,
    trip_id UUID NOT NULL,
    boarding_stop_id UUID NOT NULL,
    FOREIGN KEY (ticket_id, booking_id, trip_id) REFERENCES ticket (ticket_id, booking_id, trip_id),
    FOREIGN KEY (booking_id, trip_id, boarding_stop_id) REFERENCES booking (booking_id, trip_id, from_stop_id),
    staff_account_id UUID NOT NULL REFERENCES identity_account(account_id),
    checked_in_at TIMESTAMPTZ NOT NULL,
    FOREIGN KEY(ticket_id, staff_account_id, checked_in_at)
        REFERENCES ticket(ticket_id, checked_in_by_staff_id, checked_in_at)
);
CREATE TABLE reconciliation_case (
    reconciliation_id UUID PRIMARY KEY,
    attempt_id UUID NOT NULL REFERENCES payment_attempt(attempt_id),
    source_transaction_id UUID REFERENCES payment_transaction(transaction_id),
    reason TEXT NOT NULL,
    affected_amount_vnd BIGINT CHECK (affected_amount_vnd >= 0),
    status TEXT NOT NULL CHECK (status IN ('ReviewRequired','Resolved')),
    created_at TIMESTAMPTZ NOT NULL
);
CREATE UNIQUE INDEX reconciliation_source_reason ON reconciliation_case(source_transaction_id, reason)
    WHERE source_transaction_id IS NOT NULL;
CREATE UNIQUE INDEX reconciliation_attempt_reason ON reconciliation_case(attempt_id, reason)
    WHERE source_transaction_id IS NULL;
CREATE TABLE refund_request (
    refund_id UUID PRIMARY KEY,
    booking_id UUID NOT NULL REFERENCES booking(booking_id),
    source_transaction_id UUID NOT NULL REFERENCES payment_transaction(transaction_id),
    idempotency_key TEXT NOT NULL CHECK (btrim(idempotency_key) <> ''),
    requested_amount_vnd BIGINT NOT NULL CHECK (requested_amount_vnd > 0),
    reason TEXT NOT NULL,
    status TEXT NOT NULL CHECK (status IN ('Pending','Completed','Failed')),
    created_at TIMESTAMPTZ NOT NULL
);

CREATE UNIQUE INDEX refund_obligation_key_uk ON refund_request (idempotency_key);
CREATE INDEX refund_source_idx ON refund_request (source_transaction_id);
