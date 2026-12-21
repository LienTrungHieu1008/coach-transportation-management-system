-- CTMS-21 tourism demo. Run with psql -X -1 -v ON_ERROR_STOP=1, after Flyway.
-- Dedicated disposable database only. Stable IDs and date-keyed trips enable replay.
DO $$
BEGIN
    IF current_database() <> 'ctms21_tourism' OR current_user <> 'ctms21_demo' THEN
        RAISE EXCEPTION 'Expected isolated ctms21_tourism database and ctms21_demo user';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM flyway_schema_history WHERE version = '12' AND success) THEN
        RAISE EXCEPTION 'Flyway V12 is required';
    END IF;
END $$;

SELECT pg_advisory_xact_lock(210005);

CREATE TEMP TABLE tourism_points (code text, name text, address text) ON COMMIT DROP;
INSERT INTO tourism_points VALUES
    ('hcm', 'TP.HCM - Bến xe Miền Đông', '292 Đinh Bộ Lĩnh, TP.HCM'),
    ('bao-loc', 'Bảo Lộc - Bến xe Đức Long', '284 Trần Phú, Bảo Lộc'),
    ('da-lat', 'Đà Lạt - Bến xe Liên tỉnh', '01 Tô Hiến Thành, Đà Lạt'),
    ('la-gi', 'La Gi - Bến xe La Gi', '206 Thống Nhất, La Gi'),
    ('phan-thiet', 'Phan Thiết - Bến xe phía Bắc', '01 Từ Văn Tư, Phan Thiết'),
    ('phan-rang', 'Phan Rang - Bến xe Phan Rang', '23 Thống Nhất, Phan Rang'),
    ('vinh-hy', 'Vĩnh Hy - Điểm cuối xe buýt Vĩnh Hy', 'Thôn Vĩnh Hy'),
    ('nha-trang', 'Nha Trang - Bến xe phía Bắc', '01 đường 2 Tháng 4, Nha Trang'),
    ('vung-tau', 'Vũng Tàu - Bến xe Vũng Tàu', '192 Nam Kỳ Khởi Nghĩa, Vũng Tàu'),
    ('can-tho', 'Cần Thơ - Bến xe Trung tâm', 'Đường dẫn cầu Cần Thơ, Cái Răng'),
    ('long-xuyen', 'Long Xuyên - Bến xe Long Xuyên', '392 Phạm Cự Lượng, Long Xuyên'),
    ('chau-doc', 'Châu Đốc - Bến xe Châu Đốc', '26 Hồ Tùng Mậu, Châu Đốc'),
    ('da-nang', 'Đà Nẵng - Bến xe Trung tâm', '148 Tôn Đức Thắng, Đà Nẵng'),
    ('hue', 'Huế - Bến xe phía Nam', '97 An Dương Vương, Huế'),
    ('tam-ky', 'Tam Kỳ - Bến xe Tam Kỳ', 'QL1A, Tam Kỳ');

INSERT INTO stop (stop_id, stop_name, address)
SELECT md5('tourism-stop-' || code)::uuid, name, address FROM tourism_points
ON CONFLICT (stop_id) DO NOTHING;

CREATE TEMP TABLE tourism_routes (
    code text, stops text[], minutes int[], fares int[], plate_series text
) ON COMMIT DROP;
-- Fictional plate series per route. Slot 1, 2 or 3 supplies the final digit.
INSERT INTO tourism_routes VALUES
    ('hcm-da-lat', ARRAY['hcm','bao-loc','da-lat'], ARRAY[0,240,390], ARRAY[150000,95000], '51B-3121'),
    ('hcm-la-gi', ARRAY['hcm','la-gi'], ARRAY[0,180], ARRAY[150000], '51B-3122'),
    ('hcm-vinh-hy', ARRAY['hcm','phan-rang','vinh-hy'], ARRAY[0,360,430], ARRAY[220000,60000], '51B-3123'),
    ('hcm-nha-trang', ARRAY['hcm','phan-thiet','nha-trang'], ARRAY[0,230,570], ARRAY[160000,180000], '51B-3124'),
    ('hcm-vung-tau', ARRAY['hcm','vung-tau'], ARRAY[0,150], ARRAY[120000], '51B-3125'),
    ('can-tho-chau-doc', ARRAY['can-tho','long-xuyen','chau-doc'], ARRAY[0,120,210], ARRAY[105000,70000], '65B-2410'),
    ('can-tho-hcm', ARRAY['can-tho','hcm'], ARRAY[0,240], ARRAY[160000], '65B-2411'),
    ('da-nang-hue', ARRAY['da-nang','hue'], ARRAY[0,150], ARRAY[110000], '43B-2650'),
    ('da-nang-nha-trang', ARRAY['da-nang','tam-ky','nha-trang'], ARRAY[0,100,600], ARRAY[75000,300000], '43B-2651');

INSERT INTO route (route_id, route_code, route_name)
SELECT md5('tourism-route-' || r.code)::uuid, 'TOURISM-' || r.code,
       a.name || ' → ' || b.name
FROM tourism_routes r JOIN tourism_points a ON a.code = r.stops[1]
JOIN tourism_points b ON b.code = r.stops[cardinality(r.stops)]
ON CONFLICT (route_id) DO NOTHING;

INSERT INTO route_stop (route_id, stop_id, stop_order)
SELECT md5('tourism-route-' || r.code)::uuid, md5('tourism-stop-' || s.code)::uuid, s.ord - 1
FROM tourism_routes r CROSS JOIN LATERAL unnest(r.stops) WITH ORDINALITY s(code, ord)
WHERE NOT EXISTS (SELECT 1 FROM route_stop rs
                  WHERE rs.route_id = md5('tourism-route-' || r.code)::uuid
                    AND rs.stop_id = md5('tourism-stop-' || s.code)::uuid)
ON CONFLICT (route_id, stop_id) DO NOTHING;

CREATE TEMP TABLE tourism_slots ON COMMIT DROP AS
SELECT r.*, slot, (ARRAY[time '06:00', time '13:00', time '22:30'])[slot] AS departure,
       md5('tourism-schedule-' || r.code || '-' || slot)::uuid AS schedule_id,
       md5('tourism-vehicle-' || r.code || '-' || slot)::uuid AS vehicle_id
FROM tourism_routes r CROSS JOIN generate_series(1,3) slot;

INSERT INTO vehicle (vehicle_id, vehicle_code, license_plate, vehicle_type, capacity, layout_template, seat_layout_id)
SELECT vehicle_id, 'TOURISM-' || code || '-' || slot, plate_series || slot,
       CASE WHEN slot = 2 THEN 'Limousine 16 chỗ' ELSE 'Xe ghế ngồi 29 chỗ' END,
       CASE WHEN slot = 2 THEN 16 ELSE 29 END,
       CASE WHEN slot = 2 THEN 'LIMO_16' ELSE 'SEATED_29' END,
       md5('tourism-layout-' || vehicle_id)::uuid
FROM tourism_slots ON CONFLICT (vehicle_id) DO NOTHING;

WITH positions AS (
    SELECT vehicle_id, row_no, col_no,
           row_number() OVER (PARTITION BY vehicle_id ORDER BY row_no, col_no) AS seat_no
    FROM tourism_slots CROSS JOIN generate_series(0,6) row_no CROSS JOIN generate_series(0,4) col_no
    WHERE (slot = 2 AND ((row_no < 4 AND col_no IN (0,2,3)) OR (row_no = 4 AND col_no < 4)))
       OR (slot <> 2 AND (row_no = 6 OR col_no IN (0,1,3,4)))
)
INSERT INTO physical_seat (physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column)
SELECT md5('tourism-seat-' || vehicle_id || '-' || seat_no)::uuid, vehicle_id,
       'S' || lpad(seat_no::text,2,'0'), 0, row_no, col_no
FROM positions p
WHERE NOT EXISTS (SELECT 1 FROM physical_seat ps
                  WHERE ps.physical_seat_id = md5('tourism-seat-' || p.vehicle_id || '-' || p.seat_no)::uuid)
ON CONFLICT (physical_seat_id) DO NOTHING;

CREATE TEMP TABLE tourism_dates ON COMMIT DROP AS
SELECT (CURRENT_TIMESTAMP AT TIME ZONE 'Asia/Ho_Chi_Minh')::date + 1 AS first_day;

INSERT INTO schedule (schedule_id, route_id, operating_days, first_stop_departure_time, operating_start_date, operating_end_date)
SELECT schedule_id, md5('tourism-route-' || code)::uuid, 'DAILY', departure, first_day, first_day + 13
FROM tourism_slots CROSS JOIN tourism_dates
ON CONFLICT (schedule_id) DO UPDATE SET operating_end_date = greatest(schedule.operating_end_date, excluded.operating_end_date);

CREATE TEMP TABLE tourism_trips ON COMMIT DROP AS
SELECT s.*, first_day + day_offset AS travel_day,
       md5('tourism-trip-' || s.schedule_id || '-' || (first_day + day_offset))::uuid AS trip_id,
       ((first_day + day_offset + departure) AT TIME ZONE 'Asia/Ho_Chi_Minh') AS start_time
FROM tourism_slots s CROSS JOIN tourism_dates CROSS JOIN generate_series(0,13) day_offset;

INSERT INTO trip (trip_id, route_id, schedule_id, vehicle_id, departure_date, status, trip_code)
SELECT trip_id, md5('tourism-route-' || code)::uuid, schedule_id, vehicle_id, travel_day, 'Scheduled',
       'TOURISM-' || code || '-' || slot || '-' || travel_day
FROM tourism_trips demo WHERE NOT EXISTS (SELECT 1 FROM trip t WHERE t.trip_id = demo.trip_id) ON CONFLICT (trip_id) DO NOTHING;

INSERT INTO trip_stop (trip_id, route_id, stop_id, planned_arrival_time, planned_departure_time)
SELECT trip_id, md5('tourism-route-' || code)::uuid, md5('tourism-stop-' || stops[i])::uuid,
       CASE WHEN i > 1 THEN start_time + (minutes[i] - CASE WHEN i < cardinality(stops) THEN 10 ELSE 0 END) * interval '1 minute' END,
       CASE WHEN i < cardinality(stops) THEN start_time + minutes[i] * interval '1 minute' END
FROM tourism_trips CROSS JOIN LATERAL generate_subscripts(stops,1) i
ON CONFLICT (trip_id, stop_id) DO NOTHING;

INSERT INTO leg_fare (trip_id, from_stop_id, to_stop_id, fare_amount_vnd)
SELECT trip_id, md5('tourism-stop-' || stops[i])::uuid, md5('tourism-stop-' || stops[i+1])::uuid,
       fares[i] + (slot - 1)*15000
FROM tourism_trips CROSS JOIN LATERAL generate_subscripts(fares,1) i
ON CONFLICT (trip_id, from_stop_id, to_stop_id) DO NOTHING;
