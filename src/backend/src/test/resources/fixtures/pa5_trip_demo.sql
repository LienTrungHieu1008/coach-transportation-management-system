-- PA5 CTMS-21 runtime demo data. Never use as a Flyway migration or in production.
-- Execute the whole file in one transaction on a fresh, isolated DB after Flyway V1-V4.
-- Stop names/addresses refer to real public terminals; route operation, trips, vehicles,
-- seat identities/layouts and fares below are synthetic demo data.

SET LOCAL TIME ZONE 'UTC';

INSERT INTO route (route_id, route_code, route_name, is_active)
VALUES (
    '21000000-0000-4000-8000-000000000001',
    'PA5-DEMO-NORTH-SOUTH',
    'DEMO ONLY - Nước Ngầm đến Phủ Lý đến Ninh Bình đến Bắc Vinh',
    TRUE
);

INSERT INTO stop (stop_id, stop_name, address, is_active)
VALUES
    ('21000000-0000-4000-8000-000000000101', 'Bến xe Nước Ngầm',
     'Số 1, đường Ngọc Hồi, Hà Nội', TRUE),
    ('21000000-0000-4000-8000-000000000102', 'Bến xe Phủ Lý',
     'Quốc lộ 1A, phường Phù Vân, tỉnh Ninh Bình', TRUE),
    ('21000000-0000-4000-8000-000000000103', 'Bến xe trung tâm Ninh Bình',
     '207 Lê Đại Hành, phường Hoa Lư, tỉnh Ninh Bình', TRUE),
    ('21000000-0000-4000-8000-000000000104', 'Bến xe Bắc Vinh',
     'Phường Vinh Hưng, tỉnh Nghệ An', TRUE);

INSERT INTO route_stop (route_id, stop_id, stop_order)
VALUES
    ('21000000-0000-4000-8000-000000000001', '21000000-0000-4000-8000-000000000101', 0),
    ('21000000-0000-4000-8000-000000000001', '21000000-0000-4000-8000-000000000102', 1),
    ('21000000-0000-4000-8000-000000000001', '21000000-0000-4000-8000-000000000103', 2),
    ('21000000-0000-4000-8000-000000000001', '21000000-0000-4000-8000-000000000104', 3);

INSERT INTO vehicle (
    vehicle_id, vehicle_code, license_plate, vehicle_type, capacity,
    layout_template, seat_layout_id, is_active
)
VALUES
    ('21000000-0000-4000-8000-000000000201', 'PA5-DEMO-VEHICLE-29', 'DEMO-PA5-29-001',
     'DEMO ONLY - Xe ghế ngồi 29 chỗ', 29, 'SEATED_29',
     '21000000-0000-4000-8000-000000000301', TRUE),
    ('21000000-0000-4000-8000-000000000202', 'PA5-DEMO-VEHICLE-45', 'DEMO-PA5-45-001',
     'DEMO ONLY - Xe ghế ngồi 45 chỗ', 45, 'SEATED_45',
     '21000000-0000-4000-8000-000000000302', TRUE),
    ('21000000-0000-4000-8000-000000000203', 'PA5-DEMO-VEHICLE-16', 'DEMO-PA5-16-001',
     'DEMO ONLY - Limousine 16 chỗ', 16, 'LIMO_16',
     '21000000-0000-4000-8000-000000000303', TRUE),
    ('21000000-0000-4000-8000-000000000204', 'PA5-DEMO-VEHICLE-34', 'DEMO-PA5-34-001',
     'DEMO ONLY - Xe giường nằm 34 chỗ', 34, 'SLEEPER_34',
     '21000000-0000-4000-8000-000000000304', TRUE);

-- Deterministic layout coordinates and IDs; no physical-seat ID is derived at read time.
WITH vehicles (vehicle_order, vehicle_id, template_code, last_row) AS (
    VALUES
        (1, '21000000-0000-4000-8000-000000000201'::uuid, 'SEATED_29', 6),
        (2, '21000000-0000-4000-8000-000000000202'::uuid, 'SEATED_45', 10),
        (3, '21000000-0000-4000-8000-000000000203'::uuid, 'LIMO_16', 4),
        (4, '21000000-0000-4000-8000-000000000204'::uuid, 'SLEEPER_34', 5)
),
positions AS (
    SELECT v.vehicle_order, v.vehicle_id, v.template_code, v.last_row,
           deck_pos.deck, row_pos.seat_row, column_pos.seat_column,
           CASE
               WHEN v.template_code = 'SLEEPER_34' AND deck_pos.deck = 0 THEN 'L'
               WHEN v.template_code = 'SLEEPER_34' THEN 'U'
               ELSE 'S'
           END AS label_prefix
    FROM vehicles v
    CROSS JOIN LATERAL generate_series(
        0, CASE WHEN v.template_code = 'SLEEPER_34' THEN 1 ELSE 0 END
    ) AS deck_pos(deck)
    CROSS JOIN LATERAL generate_series(0, v.last_row) AS row_pos(seat_row)
    CROSS JOIN LATERAL generate_series(0, 4) AS column_pos(seat_column)
    WHERE
        (v.template_code IN ('SEATED_29', 'SEATED_45')
            AND (row_pos.seat_row = v.last_row
                OR column_pos.seat_column IN (0, 1, 3, 4)))
        OR (v.template_code = 'LIMO_16'
            AND ((row_pos.seat_row = v.last_row
                    AND column_pos.seat_column <= 3)
                OR (row_pos.seat_row < v.last_row
                    AND column_pos.seat_column IN (0, 2, 3))))
        OR (v.template_code = 'SLEEPER_34'
            AND ((row_pos.seat_row < v.last_row
                    AND column_pos.seat_column IN (0, 2, 4))
                OR (row_pos.seat_row = v.last_row
                    AND column_pos.seat_column IN (0, 4))))
),
numbered AS (
    SELECT positions.*,
           row_number() OVER (
               PARTITION BY vehicle_id, deck ORDER BY seat_row, seat_column
           ) AS seat_number,
           row_number() OVER (
               ORDER BY vehicle_order, deck, seat_row, seat_column
           ) AS global_number
    FROM positions
)
INSERT INTO physical_seat (
    physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column
)
SELECT ('21000000-0000-4000-8000-' || lpad((1000 + global_number)::text, 12, '0'))::uuid,
       vehicle_id,
       label_prefix || lpad(seat_number::text, 2, '0'),
       deck, seat_row, seat_column
FROM numbered
ORDER BY global_number;

INSERT INTO schedule (schedule_id, route_id, operating_days, first_stop_departure_time)
VALUES
    ('21000000-0000-4000-8000-000000000401', '21000000-0000-4000-8000-000000000001', 'DAILY', TIME '06:00'),
    ('21000000-0000-4000-8000-000000000402', '21000000-0000-4000-8000-000000000001', 'DAILY', TIME '09:00'),
    ('21000000-0000-4000-8000-000000000403', '21000000-0000-4000-8000-000000000001', 'DAILY', TIME '13:00'),
    ('21000000-0000-4000-8000-000000000404', '21000000-0000-4000-8000-000000000001', 'DAILY', TIME '22:30');

-- D is tomorrow at execution time in Vietnam. The fourth Trip boards at Stop 2 on D+1.
WITH runtime AS (
    SELECT (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')::date + 1 AS demo_date
),
trips (trip_suffix, schedule_suffix, vehicle_suffix, departure_time) AS (
    VALUES
        (501, 401, 201, TIME '06:00'),
        (502, 402, 202, TIME '09:00'),
        (503, 403, 203, TIME '13:00'),
        (504, 404, 204, TIME '22:30')
)
INSERT INTO trip (trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
SELECT ('21000000-0000-4000-8000-' || lpad(trips.trip_suffix::text, 12, '0'))::uuid,
       '21000000-0000-4000-8000-000000000001'::uuid,
       ('21000000-0000-4000-8000-' || lpad(trips.schedule_suffix::text, 12, '0'))::uuid,
       ('21000000-0000-4000-8000-' || lpad(trips.vehicle_suffix::text, 12, '0'))::uuid,
       runtime.demo_date, 'Scheduled'
FROM trips CROSS JOIN runtime;

-- Runtime schedule/times/fares are synthetic and intentionally conspicuous as demo data.
WITH runtime AS (
    SELECT (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')::date + 1 AS demo_date
),
plans (trip_suffix, departure_time) AS (
    VALUES
        (501, TIME '06:00'),
        (502, TIME '09:00'),
        (503, TIME '13:00'),
        (504, TIME '22:30')
),
departures AS (
    SELECT plans.trip_suffix,
           (runtime.demo_date + plans.departure_time) AT TIME ZONE 'Asia/Ho_Chi_Minh' AS first_departure
    FROM plans CROSS JOIN runtime
),
stops (stop_suffix, stop_order, arrival_minutes, departure_minutes) AS (
    VALUES
        (101, 0, NULL::integer, 0),
        (102, 1, 110, 120),
        (103, 2, 195, 205),
        (104, 3, 375, NULL::integer)
)
INSERT INTO trip_stop (trip_id, route_id, stop_id, planned_arrival_time, planned_departure_time)
SELECT ('21000000-0000-4000-8000-' || lpad(departures.trip_suffix::text, 12, '0'))::uuid,
       '21000000-0000-4000-8000-000000000001'::uuid,
       ('21000000-0000-4000-8000-' || lpad(stops.stop_suffix::text, 12, '0'))::uuid,
       departures.first_departure + (stops.arrival_minutes * INTERVAL '1 minute'),
       departures.first_departure + (stops.departure_minutes * INTERVAL '1 minute')
FROM departures CROSS JOIN stops
ORDER BY departures.trip_suffix, stops.stop_order;

WITH fares (trip_suffix, from_suffix, to_suffix, fare_amount_vnd) AS (
    VALUES
        (501, 101, 102, 70000::bigint), (501, 102, 103, 55000), (501, 103, 104, 100000),
        (502, 101, 102, 65000), (502, 102, 103, 50000), (502, 103, 104, 95000),
        (503, 101, 102, 95000), (503, 102, 103, 85000), (503, 103, 104, 145000),
        (504, 101, 102, 80000), (504, 102, 103, 65000), (504, 103, 104, 120000)
)
INSERT INTO leg_fare (trip_id, from_stop_id, to_stop_id, fare_amount_vnd)
SELECT ('21000000-0000-4000-8000-' || lpad(fares.trip_suffix::text, 12, '0'))::uuid,
       ('21000000-0000-4000-8000-' || lpad(fares.from_suffix::text, 12, '0'))::uuid,
       ('21000000-0000-4000-8000-' || lpad(fares.to_suffix::text, 12, '0'))::uuid,
       fares.fare_amount_vnd
FROM fares;
