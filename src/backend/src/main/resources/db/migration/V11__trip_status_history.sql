CREATE TABLE trip_status_history (
    change_id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    trip_id UUID NOT NULL REFERENCES trip (trip_id),
    staff_id UUID NOT NULL REFERENCES identity_account (account_id),
    previous_status TEXT NOT NULL,
    next_status TEXT NOT NULL,
    changed_at TIMESTAMPTZ NOT NULL,
    cancellation_reason TEXT,
    operation_id UUID UNIQUE,
    CHECK ((next_status = 'Cancelled') = (operation_id IS NOT NULL)),
    CHECK (
        (previous_status = 'Scheduled' AND next_status = 'Departed' AND cancellation_reason IS NULL)
        OR (previous_status = 'Departed' AND next_status = 'Completed' AND cancellation_reason IS NULL)
        OR (previous_status = 'Scheduled' AND next_status = 'Cancelled'
            AND cancellation_reason IS NOT NULL AND length(btrim(cancellation_reason)) > 0)
    )
);

CREATE INDEX ix_trip_status_history_trip ON trip_status_history (trip_id, change_id);
