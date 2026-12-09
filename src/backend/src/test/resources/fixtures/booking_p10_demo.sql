-- Isolated P10 scenarios; preserve every UUID/fare in the shared PA5 fixture.
INSERT INTO identity_account(account_id,email,password_hash,full_name,phone,role,status)
VALUES ('ca190000-0000-4000-8000-000000000801','p10.staff@example.invalid','!DISABLED_DEMO_NO_CREDENTIAL',
        'P10 Demo Staff','0000000081','STAFF','DISABLED');

INSERT INTO trip(trip_id,route_id,schedule_id,vehicle_id,departure_date,status)
SELECT CASE WHEN trip_id='21000000-0000-4000-8000-000000000503'::uuid
            THEN 'ca190000-0000-4000-8000-000000000701'::uuid
            ELSE 'ca190000-0000-4000-8000-000000000702'::uuid END,
       route_id,schedule_id,vehicle_id,departure_date,status
FROM trip WHERE trip_id IN ('21000000-0000-4000-8000-000000000503','21000000-0000-4000-8000-000000000504');

INSERT INTO trip_stop(trip_id,route_id,stop_id,planned_arrival_time,planned_departure_time)
SELECT CASE WHEN trip_id='21000000-0000-4000-8000-000000000503'::uuid
            THEN 'ca190000-0000-4000-8000-000000000701'::uuid
            ELSE 'ca190000-0000-4000-8000-000000000702'::uuid END,
       route_id,stop_id,planned_arrival_time,planned_departure_time
FROM trip_stop WHERE trip_id IN ('21000000-0000-4000-8000-000000000503','21000000-0000-4000-8000-000000000504');

INSERT INTO leg_fare(trip_id,from_stop_id,to_stop_id,fare_amount_vnd)
SELECT CASE WHEN trip_id='21000000-0000-4000-8000-000000000503'::uuid
            THEN 'ca190000-0000-4000-8000-000000000701'::uuid
            ELSE 'ca190000-0000-4000-8000-000000000702'::uuid END,
       from_stop_id,to_stop_id,
       CASE WHEN trip_id='21000000-0000-4000-8000-000000000503'::uuid THEN 50000
            WHEN from_stop_id='21000000-0000-4000-8000-000000000101'::uuid THEN 11111 ELSE 11112 END
FROM leg_fare WHERE trip_id IN ('21000000-0000-4000-8000-000000000503','21000000-0000-4000-8000-000000000504');
