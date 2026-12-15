-- Only the two disposable A02 race-test schemas may use this cleanup.
SELECT 1 / CASE
    WHEN current_database() = 'team11_test'
        AND current_user = 'team11_test'
        AND current_schema() IN ('a02_stop_concurrency_it', 'a02_assignment_race_it')
    THEN 1 ELSE 0
END;

-- Tests own every row in these schemas; include the entire FK graph without CASCADE.
TRUNCATE TABLE payment_attempt, payment_transaction, payment_inbox, ticket, ticket_check_in_audit, reconciliation_case, refund_request, booking_cancellation,
    seat_allocation, booking_seat, booking,
    leg_fare, trip_stop, trip, schedule, physical_seat, vehicle,
    route_stop, stop, route;
