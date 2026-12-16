-- P08 snapshots and idempotent creation. Preserve bookings created before P08.
ALTER TABLE booking
    ADD COLUMN booking_reference TEXT,
    ADD COLUMN contact_name TEXT,
    ADD COLUMN contact_email TEXT,
    ADD COLUMN contact_phone TEXT,
    ADD COLUMN boarding_time TIMESTAMPTZ,
    ADD COLUMN alighting_time TIMESTAMPTZ,
    ADD COLUMN creation_request_key UUID,
    ADD COLUMN creation_payload_hash TEXT;

UPDATE booking
SET booking_reference = 'BK-' || upper(replace(booking_id::text, '-', ''));

ALTER TABLE booking
    ALTER COLUMN booking_reference SET NOT NULL,
    ADD CONSTRAINT booking_reference_nonblank CHECK (booking_reference ~ '[^[:space:]]'),
    ADD CONSTRAINT booking_creation_request_uk UNIQUE (passenger_account_id, creation_request_key),
    ADD CONSTRAINT booking_creation_request_pair CHECK (
        (creation_request_key IS NULL AND creation_payload_hash IS NULL)
        OR (creation_request_key IS NOT NULL AND creation_payload_hash ~ '^[0-9a-f]{64}$'
            AND creation_payload_hash IS NOT NULL)
    ),
    ADD CONSTRAINT booking_creation_snapshot_required CHECK (
        creation_request_key IS NULL OR (
            contact_name IS NOT NULL AND contact_name ~ '[^[:space:]]'
            AND contact_email IS NOT NULL AND contact_email ~ '[^[:space:]]'
            AND contact_phone IS NOT NULL AND contact_phone ~ '[^[:space:]]'
            AND boarding_time IS NOT NULL AND alighting_time IS NOT NULL
            AND isfinite(boarding_time) AND isfinite(alighting_time)
            AND boarding_time < alighting_time
        )
    );

CREATE UNIQUE INDEX booking_reference_ci_uk ON booking (upper(booking_reference));

ALTER TABLE booking_seat ADD COLUMN seat_label TEXT;
ALTER TABLE booking_seat ADD CONSTRAINT booking_seat_label_nonblank
    CHECK (seat_label IS NULL OR seat_label ~ '[^[:space:]]');

-- Existing seed and legacy writers omit booking_reference. P08 supplies its
-- own reference and snapshots together with the creation request key.
CREATE FUNCTION booking_fill_legacy_reference() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NEW.booking_reference IS NULL AND NEW.creation_request_key IS NULL THEN
        NEW.booking_reference := 'BK-' || upper(replace(NEW.booking_id::text, '-', ''));
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER booking_fill_legacy_reference_trigger
    BEFORE INSERT ON booking
    FOR EACH ROW EXECUTE FUNCTION booking_fill_legacy_reference();
