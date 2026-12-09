-- CTMS-18 contract alignment for isolated tests/demo; not an assigned Flyway migration.
ALTER TABLE booking
    ADD CONSTRAINT booking_trip_uk UNIQUE (booking_id, trip_id),
    ADD CONSTRAINT booking_boarding_uk UNIQUE (booking_id, trip_id, from_stop_id);
ALTER TABLE booking ADD COLUMN IF NOT EXISTS fulfilled_by_transaction_id UUID UNIQUE
    REFERENCES payment_transaction(transaction_id);
ALTER TABLE payment_attempt ADD COLUMN result_unknown BOOLEAN NOT NULL DEFAULT FALSE;

ALTER TABLE ticket
    ADD COLUMN booking_id UUID,
    ADD COLUMN trip_id UUID,
    ADD COLUMN physical_seat_id UUID;
UPDATE ticket t SET booking_id=s.booking_id, trip_id=b.trip_id, physical_seat_id=s.physical_seat_id
FROM booking_seat s JOIN booking b USING (booking_id) WHERE t.booking_seat_id=s.booking_seat_id;
ALTER TABLE ticket
    ALTER COLUMN booking_id SET NOT NULL,
    ALTER COLUMN trip_id SET NOT NULL,
    ALTER COLUMN physical_seat_id SET NOT NULL,
    ADD CONSTRAINT ticket_seat_fk FOREIGN KEY (booking_seat_id, booking_id, physical_seat_id)
        REFERENCES booking_seat (booking_seat_id, booking_id, physical_seat_id),
    ADD CONSTRAINT ticket_trip_fk FOREIGN KEY (booking_id, trip_id) REFERENCES booking (booking_id, trip_id),
    ADD CONSTRAINT ticket_parent_uk UNIQUE (ticket_id, booking_id, trip_id),
    DROP CONSTRAINT ticket_ticket_code_check,
    ADD CONSTRAINT ticket_code_valid CHECK (ticket_code ~ '^[A-Za-z0-9-]{1,64}$');

ALTER TABLE ticket_check_in_audit
    ADD COLUMN booking_id UUID,
    ADD COLUMN trip_id UUID,
    ADD COLUMN boarding_stop_id UUID;
UPDATE ticket_check_in_audit a SET booking_id=t.booking_id, trip_id=t.trip_id, boarding_stop_id=b.from_stop_id
FROM ticket t JOIN booking b USING (booking_id) WHERE a.ticket_id=t.ticket_id;
ALTER TABLE ticket_check_in_audit
    ALTER COLUMN booking_id SET NOT NULL,
    ALTER COLUMN trip_id SET NOT NULL,
    ALTER COLUMN boarding_stop_id SET NOT NULL,
    ADD CONSTRAINT audit_ticket_fk FOREIGN KEY (ticket_id, booking_id, trip_id)
        REFERENCES ticket (ticket_id, booking_id, trip_id),
    ADD CONSTRAINT audit_boarding_fk FOREIGN KEY (booking_id, trip_id, boarding_stop_id)
        REFERENCES booking (booking_id, trip_id, from_stop_id);

-- Old demo databases may already contain the refund key introduced by P10.
ALTER TABLE refund_request ADD COLUMN IF NOT EXISTS idempotency_key TEXT;
UPDATE refund_request SET idempotency_key='LEGACY:' || refund_id::text WHERE idempotency_key IS NULL;
ALTER TABLE refund_request
    ALTER COLUMN idempotency_key SET NOT NULL,
    DROP CONSTRAINT IF EXISTS refund_request_source_transaction_id_key;
CREATE UNIQUE INDEX IF NOT EXISTS refund_obligation_key_uk ON refund_request (idempotency_key);
ALTER TABLE refund_request
    DROP CONSTRAINT IF EXISTS refund_obligation_key_nonblank,
    ADD CONSTRAINT refund_obligation_key_nonblank CHECK (btrim(idempotency_key) <> '');
CREATE INDEX IF NOT EXISTS refund_source_idx ON refund_request (source_transaction_id);
