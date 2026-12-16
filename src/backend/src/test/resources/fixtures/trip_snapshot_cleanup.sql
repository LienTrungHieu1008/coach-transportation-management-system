-- Only for dedicated A02 PostgreSQL integration-test schemas.
-- These tests commit trip_demo.sql so concurrent connections can observe it.
-- V6 deliberately makes historically assigned Vehicle/PhysicalSeat rows immutable,
-- so row-level DELETE is not a valid cleanup mechanism anymore.

-- Fail closed before TRUNCATE if this is not the repository's isolated test database.
SELECT 1 / CASE
    WHEN current_database() = 'team11_test'
        AND current_user = 'team11_test'
        AND left(current_schema(), 4) = 'a02_'
    THEN 1
    ELSE 0
END;

-- Keep writers out between ownership verification and TRUNCATE. The isolated
-- @Sql execution commits these locks and cleanup together.
LOCK TABLE
    trip_status_history,
    booking_cancellation,
    refund_request,
    reconciliation_case,
    ticket_check_in_audit,
    ticket,
    payment_inbox,
    payment_transaction,
    payment_attempt,
    seat_allocation,
    booking_seat,
    booking,
    leg_fare,
    trip_stop,
    trip,
    schedule,
    physical_seat,
    vehicle,
    route_stop,
    route,
    stop
IN ACCESS EXCLUSIVE MODE;

-- The cleanup owns only trip_demo.sql rows. Abort rather than deleting any
-- unrelated fixture or data left by another test.
SELECT 1 / CASE
    WHEN NOT EXISTS (SELECT 1 FROM booking)
        AND NOT EXISTS (SELECT 1 FROM trip_status_history)
        AND NOT EXISTS (SELECT 1 FROM booking_cancellation)
        AND NOT EXISTS (SELECT 1 FROM refund_request)
        AND NOT EXISTS (SELECT 1 FROM reconciliation_case)
        AND NOT EXISTS (SELECT 1 FROM ticket_check_in_audit)
        AND NOT EXISTS (SELECT 1 FROM ticket)
        AND NOT EXISTS (SELECT 1 FROM payment_inbox)
        AND NOT EXISTS (SELECT 1 FROM payment_transaction)
        AND NOT EXISTS (SELECT 1 FROM payment_attempt)
        AND NOT EXISTS (SELECT 1 FROM booking_seat)
        AND NOT EXISTS (SELECT 1 FROM seat_allocation)
        AND NOT EXISTS (
            SELECT 1 FROM leg_fare
            WHERE (trip_id, from_stop_id, to_stop_id) NOT IN (
                ('11111111-1111-4111-8111-111111111111',
                 '22222222-2222-4222-8222-222222222222',
                 '33333333-3333-4333-8333-333333333333'),
                ('11111111-1111-4111-8111-111111111111',
                 '33333333-3333-4333-8333-333333333333',
                 '99999999-9999-4999-8999-999999999999'),
                ('11111111-1111-4111-8111-111111111112',
                 '22222222-2222-4222-8222-222222222222',
                 '33333333-3333-4333-8333-333333333333'),
                ('11111111-1111-4111-8111-111111111112',
                 '33333333-3333-4333-8333-333333333333',
                 '99999999-9999-4999-8999-999999999999')
            )
        )
        AND NOT EXISTS (
            SELECT 1 FROM trip_stop
            WHERE trip_id NOT IN (
                    '11111111-1111-4111-8111-111111111111',
                    '11111111-1111-4111-8111-111111111112')
                OR stop_id NOT IN (
                    '22222222-2222-4222-8222-222222222222',
                    '33333333-3333-4333-8333-333333333333',
                    '99999999-9999-4999-8999-999999999999')
        )
        AND NOT EXISTS (
            SELECT 1 FROM trip
            WHERE trip_id NOT IN (
                '11111111-1111-4111-8111-111111111111',
                '11111111-1111-4111-8111-111111111112')
        )
        AND NOT EXISTS (
            SELECT 1 FROM schedule
            WHERE schedule_id NOT IN (
                'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaa10',
                'aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaa11')
        )
        AND NOT EXISTS (
            SELECT 1 FROM physical_seat
            WHERE physical_seat_id NOT IN (
                '77777777-7777-4777-8777-777777777777',
                '88888888-8888-4888-8888-888888888888',
                '77777777-7777-4777-8777-777777777778',
                '77777777-7777-4777-8777-777777777779',
                '77777777-7777-4777-8777-777777777780',
                '77777777-7777-4777-8777-777777777781')
        )
        AND NOT EXISTS (
            SELECT 1 FROM vehicle
            WHERE vehicle_id <> '66666666-6666-4666-8666-666666666666'
        )
        AND NOT EXISTS (
            SELECT 1 FROM route_stop
            WHERE route_id <> '44444444-4444-4444-8444-444444444444'
                OR stop_id NOT IN (
                    '22222222-2222-4222-8222-222222222222',
                    '33333333-3333-4333-8333-333333333333',
                    '99999999-9999-4999-8999-999999999999')
        )
        AND NOT EXISTS (
            SELECT 1 FROM route
            WHERE route_id <> '44444444-4444-4444-8444-444444444444'
        )
        AND NOT EXISTS (
            SELECT 1 FROM stop
            WHERE stop_id NOT IN (
                '22222222-2222-4222-8222-222222222222',
                '33333333-3333-4333-8333-333333333333',
                '99999999-9999-4999-8999-999999999999')
        )
    THEN 1
    ELSE 0
END;

-- Include every table participating in the Flyway foreign-key graph explicitly.
-- No CASCADE is used, and row triggers remain enabled for normal DML.
TRUNCATE TABLE
    trip_status_history,
    booking_cancellation,
    refund_request,
    reconciliation_case,
    ticket_check_in_audit,
    ticket,
    payment_inbox,
    payment_transaction,
    payment_attempt,
    seat_allocation,
    booking_seat,
    booking,
    leg_fare,
    trip_stop,
    trip,
    schedule,
    physical_seat,
    vehicle,
    route_stop,
    route,
    stop;
