-- CTMS-20 proposal. Apply after the P09 contract upgrade; assign a Flyway version before integration.
CREATE TABLE booking_cancellation (
    cancellation_id UUID PRIMARY KEY,
    booking_id UUID NOT NULL UNIQUE REFERENCES booking(booking_id),
    source TEXT NOT NULL CHECK (source IN ('Passenger','Operator')),
    actor_account_id UUID NOT NULL REFERENCES identity_account(account_id),
    reason TEXT NOT NULL CHECK (btrim(reason) <> ''),
    cancelled_at TIMESTAMPTZ NOT NULL CHECK (isfinite(cancelled_at)),
    paid_fare_amount_vnd BIGINT NOT NULL CHECK (paid_fare_amount_vnd >= 0),
    refund_amount_vnd BIGINT NOT NULL CHECK (refund_amount_vnd >= 0 AND refund_amount_vnd <= paid_fare_amount_vnd),
    cancellation_charge_vnd BIGINT NOT NULL CHECK (cancellation_charge_vnd >= 0),
    CHECK (cancellation_charge_vnd = paid_fare_amount_vnd - refund_amount_vnd),
    CHECK (source <> 'Operator' OR cancellation_charge_vnd = 0)
);
