package vn.edu.team11.coach.booking.domain;

/** Ticket lifecycle states read by S02/S03; P09 issues Valid tickets and P10/S04 cancel them. */
public enum TicketStatus {
    Valid,
    CheckedIn,
    Cancelled
}
