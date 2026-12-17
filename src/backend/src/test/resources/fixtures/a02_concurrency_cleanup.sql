-- Only the two disposable A02 race-test schemas may use this cleanup.
SELECT 1 / CASE
    WHEN current_database() = 'team11_test'
        AND current_user = 'team11_test'
        AND current_schema() IN ('a02_stop_concurrency_it', 'a02_assignment_race_it')
    THEN 1 ELSE 0
END;

-- Tests own every row in these schemas; include the entire FK graph without CASCADE.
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
    seat_allocation, booking_seat, booking,
    leg_fare, trip_stop, trip, schedule, physical_seat, vehicle,
    route_stop, stop, route;
