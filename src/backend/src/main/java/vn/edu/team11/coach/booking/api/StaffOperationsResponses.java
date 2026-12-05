package vn.edu.team11.coach.booking.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import vn.edu.team11.coach.booking.application.BookingTickets;
import vn.edu.team11.coach.booking.application.CheckInResult;
import vn.edu.team11.coach.booking.application.StaffBookingRecord;
import vn.edu.team11.coach.booking.application.StaffLookupResult;
import vn.edu.team11.coach.booking.application.TicketSummary;
import vn.edu.team11.coach.booking.domain.CheckInFacts;

/** JSON bodies of the Staff S02/S03 endpoints (pa/PA5 contract proposal section 3). */
public final class StaffOperationsResponses {
    private StaffOperationsResponses() {
    }

    public record Ticket(String ticketCode, String travellerName, String seatCode, String ticketStatus) {
        static Ticket of(TicketSummary ticket) {
            return new Ticket(ticket.ticketCode(), ticket.travellerName(), ticket.seatCode(),
                    ticket.ticketStatus().name());
        }
    }

    public record LookupItem(UUID bookingId, String bookingReference, String bookingStatus, String paymentStatus,
                             String contactName, String contactPhone, UUID tripId,
                             UUID boardingStopId, String boardingStopName,
                             UUID alightingStopId, String alightingStopName, Instant plannedBoardingTime,
                             List<Ticket> tickets) {
        static LookupItem of(StaffBookingRecord row) {
            return new LookupItem(row.bookingId(), row.bookingReference(), row.bookingStatus().name(),
                    row.paymentStatus(), row.contactName(), row.contactPhone(), row.tripId(),
                    row.boardingStopId(), row.boardingStopName(), row.alightingStopId(), row.alightingStopName(),
                    row.plannedBoardingTime(), row.tickets().stream().map(Ticket::of).toList());
        }
    }

    public record LookupResponse(List<LookupItem> items, boolean truncated) {
        static LookupResponse of(StaffLookupResult result) {
            return new LookupResponse(result.items().stream().map(LookupItem::of).toList(), result.truncated());
        }
    }

    public record EligibilityResponse(boolean eligible, String ticketCode, String ticketStatus,
                                      String bookingReference, String bookingStatus,
                                      UUID tripId, String tripStatus, String travellerName, String seatCode,
                                      UUID boardingStopId, String boardingStopName,
                                      UUID alightingStopId, String alightingStopName,
                                      Instant plannedBoardingTime) {
        static EligibilityResponse of(CheckInFacts facts) {
            return new EligibilityResponse(true, facts.ticketCode(), facts.ticketStatus().name(),
                    facts.bookingReference(), facts.bookingStatus().name(), facts.tripId(),
                    facts.tripStatus().name(), facts.travellerName(), facts.seatCode(), facts.boardingStopId(),
                    facts.boardingStopName(), facts.alightingStopId(), facts.alightingStopName(),
                    facts.plannedBoardingTime());
        }
    }

    public record BookingTicketsResponse(String bookingReference, UUID tripId, List<Ticket> tickets) {
        static BookingTicketsResponse of(BookingTickets booking) {
            return new BookingTicketsResponse(booking.bookingReference(), booking.tripId(),
                    booking.tickets().stream().map(Ticket::of).toList());
        }
    }

    public record CheckInResponse(String ticketCode, String ticketStatus, String bookingReference, UUID tripId,
                                  Instant checkedInAt, UUID checkedInByStaffId) {
        static CheckInResponse of(CheckInResult result) {
            return new CheckInResponse(result.ticketCode(), "CheckedIn", result.bookingReference(), result.tripId(),
                    result.checkedInAt(), result.checkedInByStaffId());
        }
    }

    /** Body of POST check-ins; strings so malformed values map to INVALID_REQUEST field errors. */
    public record CheckInRequest(String ticketCode, String reviewedBoardingStopId) {
    }
}
