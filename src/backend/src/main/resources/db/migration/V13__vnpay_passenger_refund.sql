ALTER TABLE refund_request
    ADD COLUMN auto_dispatch BOOLEAN NOT NULL DEFAULT FALSE,
    ADD COLUMN dispatch_started_at TIMESTAMPTZ,
    ADD COLUMN provider_refund_id TEXT UNIQUE,
    ADD COLUMN provider_refund_status TEXT,
    ADD COLUMN refund_verified_at TIMESTAMPTZ,
    ADD CONSTRAINT refund_dispatch_scope CHECK (
        NOT auto_dispatch OR reason = 'PASSENGER_CANCELLATION'
    ),
    ADD CONSTRAINT refund_dispatch_started CHECK (
        dispatch_started_at IS NULL OR auto_dispatch
    );

CREATE INDEX refund_dispatch_pending ON refund_request (created_at, refund_id)
    WHERE auto_dispatch AND dispatch_started_at IS NULL AND status = 'Pending';
