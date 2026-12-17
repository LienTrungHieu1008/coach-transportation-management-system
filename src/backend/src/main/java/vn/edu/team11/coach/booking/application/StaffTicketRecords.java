package vn.edu.team11.coach.booking.application;

import java.util.List;
import java.util.Optional;

import vn.edu.team11.coach.booking.domain.CheckInFacts;

/**
 * Booking-owned access to Booking, Ticket and check-in records for UC-S02/S03.
 *
 * <p>The PostgreSQL implementation follows once P09 creates the Ticket table (see
 * {@code pa/PA5/ctms-30-31-ticket-lookup-checkin-contract-proposal.md}). Trip status and Stop names come
 * through {@code trip.contract}, never from Trip tables directly. While no implementation bean exists,
 * the services report the operation as unavailable instead of inventing data.
 */
public interface StaffTicketRecords {
    /**
     * Matches for one key: the first {@code limit} Bookings ordered by {@code plannedBoardingTime}, then
     * {@code bookingReference}, ascending. The order must be applied before the limit (ORDER BY before
     * LIMIT), so truncation never drops an earlier departure in favour of a later one.
     */
    List<StaffBookingRecord> lookup(StaffLookupKey key, int limit);

    /** Read-only current facts for the normalized Ticket code. */
    Optional<CheckInFacts> findForCheckIn(String ticketCode);

    /**
     * Same facts, read after locking Trip, Booking and Ticket in that order inside the caller's write
     * transaction, so the pre-save C01 check and the write see one consistent state.
     */
    Optional<CheckInFacts> lockForCheckIn(String ticketCode);

    Optional<BookingTickets> findBookingTickets(String bookingReference);

    /**
     * Marks the locked Ticket CheckedIn and appends one audit row atomically. Returns false, writing
     * nothing, when the Ticket is no longer Valid.
     */
    boolean markCheckedIn(CheckInRecord record);
}
