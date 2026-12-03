package vn.edu.team11.coach.booking.domain;

/** Explicit UC-C01 failure reasons, listed in the order the policy evaluates them. */
public enum CheckInRejection {
    TICKET_NOT_FOUND,
    WRONG_TRIP,
    ALREADY_CHECKED_IN,
    TICKET_NOT_VALID,
    BOOKING_NOT_CONFIRMED,
    TRIP_NOT_ACTIVE,
    FIRST_STOP_AFTER_DEPARTURE,
    BOARDING_STOP_MISMATCH
}
