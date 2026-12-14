-- Provisional CTMS-24 allocation. Apply after the reserved V7-V11 sequence in shared environments.
-- Legacy schedules remain readable but require an explicit operating range before new generation.
ALTER TABLE schedule ADD COLUMN operating_start_date DATE;
ALTER TABLE schedule ADD COLUMN operating_end_date DATE;
ALTER TABLE schedule ADD COLUMN retired BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE schedule ADD CONSTRAINT schedule_operating_range_valid CHECK (
    (operating_start_date IS NULL AND operating_end_date IS NULL)
    OR (operating_start_date IS NOT NULL AND operating_end_date IS NOT NULL
        AND operating_start_date <= operating_end_date)
);

-- Keep V3 inserts and existing Trip references valid. Backfill codes deterministically once.
CREATE SEQUENCE a03_trip_code_sequence AS BIGINT START WITH 1;
ALTER TABLE trip ADD COLUMN trip_code TEXT;
WITH numbered AS (
    SELECT trip_id, row_number() OVER (ORDER BY trip_id) AS ordinal FROM trip
)
UPDATE trip t SET trip_code = 'TRP-' || lpad(n.ordinal::text, 10, '0')
FROM numbered n WHERE n.trip_id = t.trip_id;
SELECT setval('a03_trip_code_sequence', GREATEST((SELECT count(*) FROM trip), 1),
    (SELECT count(*) FROM trip) > 0);
ALTER TABLE trip ALTER COLUMN trip_code SET DEFAULT
    ('TRP-' || lpad(nextval('a03_trip_code_sequence')::text, 10, '0'));
ALTER TABLE trip ALTER COLUMN trip_code SET NOT NULL;
ALTER TABLE trip ADD CONSTRAINT trip_code_uk UNIQUE (trip_code);
ALTER TABLE trip ADD CONSTRAINT trip_schedule_departure_uk UNIQUE (schedule_id, departure_date);
-- Concrete Trip Route may be revised independently when Booking history is absent.
-- Keep the Schedule reference while preserving the Trip's own Route FK and identity.
ALTER TABLE trip DROP CONSTRAINT trip_schedule_route_fk;
ALTER TABLE trip ADD CONSTRAINT trip_schedule_fk FOREIGN KEY (schedule_id) REFERENCES schedule(schedule_id);
