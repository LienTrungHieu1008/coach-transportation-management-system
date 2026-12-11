package vn.edu.team11.coach.booking.application;

import java.util.Objects;

import vn.edu.team11.coach.booking.domain.TicketStatus;

/** Operational per-seat Ticket view; no account, authentication or payment-provider data. */
public record TicketSummary(String ticketCode, String travellerName, String seatCode, TicketStatus ticketStatus) {
    public TicketSummary {
        Objects.requireNonNull(ticketCode, "ticketCode");
        Objects.requireNonNull(travellerName, "travellerName");
        Objects.requireNonNull(seatCode, "seatCode");
        Objects.requireNonNull(ticketStatus, "ticketStatus");
    }
}
