package vn.edu.team11.coach.booking.application;

import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Supplier;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.team11.coach.booking.domain.CheckInEligibilityPolicy;
import vn.edu.team11.coach.booking.domain.CheckInFacts;
import vn.edu.team11.coach.booking.domain.CheckInRejection;

/**
 * UC-S03 Check In Passenger. Invokes UC-C01 once for Staff review (read-only) and again inside the
 * write transaction, after locking, immediately before saving (BR-S03-03, BR-C01-02).
 */
@Service
public class TicketCheckInService {
    private final ObjectProvider<StaffTicketRecords> records;
    private final Clock clock;
    private final CheckInEligibilityPolicy policy = new CheckInEligibilityPolicy();

    public TicketCheckInService(ObjectProvider<StaffTicketRecords> records,
                                @Qualifier("bookingClock") Clock clock) {
        this.records = records;
        this.clock = clock;
    }

    /** First C01 invocation: returns the recorded facts for Staff review or throws the failure reason. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public CheckInFacts validate(UUID tripId, String ticketCode) {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(ticketCode, "ticketCode");
        var port = port();
        var facts = read(() -> port.findForCheckIn(ticketCode)).orElse(null);
        rejectIfIneligible(tripId, facts, null);
        return facts;
    }

    /** UC-S03 A7: list a Booking's Tickets for explicit selection; never checks the Booking in. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public BookingTickets ticketsOfBooking(UUID tripId, String bookingReference) {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(bookingReference, "bookingReference");
        var port = port();
        var booking = read(() -> port.findBookingTickets(bookingReference))
                .orElseThrow(() -> new CheckInRejectedException(CheckInRejection.TICKET_NOT_FOUND, null));
        if (!tripId.equals(booking.tripId())) {
            throw new CheckInRejectedException(CheckInRejection.WRONG_TRIP, null);
        }
        return booking;
    }

    /** Pre-save C01 under lock, then record exactly this Ticket as Checked In with audit fields. */
    @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED)
    public CheckInResult checkIn(UUID tripId, String ticketCode, UUID reviewedBoardingStopId, UUID staffAccountId) {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(ticketCode, "ticketCode");
        Objects.requireNonNull(reviewedBoardingStopId, "reviewedBoardingStopId");
        Objects.requireNonNull(staffAccountId, "staffAccountId");
        var port = port();
        try {
            var locked = port.lockForCheckIn(ticketCode);
            if (locked == null) {
                throw new StaffRecordsUnavailableException("Unverified Ticket records");
            }
            var facts = locked.orElse(null);
            rejectIfIneligible(tripId, facts, reviewedBoardingStopId);
            var checkedInAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
            var record = new CheckInRecord(facts.ticketId(), facts.bookingId(), facts.tripId(),
                    facts.boardingStopId(), staffAccountId, checkedInAt);
            if (!port.markCheckedIn(record)) {
                // The lock should make this impossible; never report success for an unwritten check-in.
                throw new StaffRecordsUnavailableException("Check-in was not recorded");
            }
            return new CheckInResult(facts.ticketCode(), facts.bookingReference(), facts.tripId(), checkedInAt,
                    staffAccountId);
        } catch (DataAccessException | TransactionException failure) {
            throw new StaffRecordsUnavailableException("Check-in could not be saved", failure);
        }
    }

    private void rejectIfIneligible(UUID tripId, CheckInFacts facts, UUID reviewedBoardingStopId) {
        var rejection = policy.firstRejection(tripId, facts, reviewedBoardingStopId);
        if (rejection.isPresent()) {
            var reason = rejection.get();
            throw new CheckInRejectedException(reason,
                    reason == CheckInRejection.ALREADY_CHECKED_IN ? facts.checkedInAt() : null);
        }
    }

    private StaffTicketRecords port() {
        var port = records.getIfAvailable();
        if (port == null) {
            throw new StaffRecordsUnavailableException("Ticket records are not available");
        }
        return port;
    }

    private static <T> T read(Supplier<T> query) {
        try {
            var result = query.get();
            if (result == null) {
                throw new StaffRecordsUnavailableException("Unverified Ticket records");
            }
            return result;
        } catch (DataAccessException | TransactionException failure) {
            throw new StaffRecordsUnavailableException("Ticket records could not be read", failure);
        }
    }
}
