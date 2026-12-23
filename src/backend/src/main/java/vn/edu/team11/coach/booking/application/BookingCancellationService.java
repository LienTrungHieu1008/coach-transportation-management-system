package vn.edu.team11.coach.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.contract.BookingOperationsPort;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.domain.BookingStatus;
import vn.edu.team11.coach.booking.domain.CancellationPolicy;
import vn.edu.team11.coach.booking.infrastructure.BookingRepository;
import vn.edu.team11.coach.booking.infrastructure.BookingRepository.CancellationBooking;
import vn.edu.team11.coach.booking.infrastructure.BookingRepository.CancellationSeat;
import vn.edu.team11.coach.booking.infrastructure.PaymentRepository;
import vn.edu.team11.coach.trip.contract.BookingOperatorCancellationPort;
import vn.edu.team11.coach.trip.contract.TripOperationsPort;
import vn.edu.team11.coach.trip.contract.TripStatus;

@Service
public class BookingCancellationService implements BookingOperationsPort, BookingOperatorCancellationPort {
    private final BookingRepository bookings;
    private final PaymentRepository payments;
    private final ObjectProvider<BookingInputs.CancellationTrips> trips;
    private final Clock clock;
    private final TripOperationsPort tripOperations;
    private final boolean autoRefund;

    public BookingCancellationService(BookingRepository bookings, PaymentRepository payments,
            ObjectProvider<BookingInputs.CancellationTrips> trips, @Qualifier("bookingClock") Clock clock,
            TripOperationsPort tripOperations, @Value("${booking.vnpay.refund.enabled:false}") boolean autoRefund) {
        this.bookings = bookings;
        this.payments = payments;
        this.trips = trips;
        this.clock = clock;
        this.tripOperations = tripOperations;
        this.autoRefund = autoRefund;
    }

    public record Confirmation(boolean confirmed, BookingStatus expectedBookingStatus,
                               long expectedRefundAmountVnd, long expectedCancellationChargeVnd) {}
    public record Preview(UUID bookingId, String bookingReference, BookingStatus bookingStatus, Instant serverTime,
                          Instant boardingTime, List<CancellationSeat> seats, boolean eligible, List<String> reasonCodes,
                          long paidFareAmountVnd, long refundAmountVnd, long cancellationChargeVnd) {}
    public record Result(UUID bookingId, BookingStatus bookingStatus, UUID cancellationId, Instant cancelledAt, String source,
                         long paidFareAmountVnd, long refundAmountVnd, long cancellationChargeVnd, String refundStatus,
                         List<PaymentRepository.Refund> refunds) {}

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Preview preview(UUID passenger, UUID bookingId) {
        var b = owned(passenger, bookingId, false);
        return evaluate(b);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Result cancel(UUID passenger, UUID bookingId, Confirmation confirmation) {
        if (confirmation == null || !confirmation.confirmed() || confirmation.expectedBookingStatus() == null
                || confirmation.expectedRefundAmountVnd() < 0 || confirmation.expectedCancellationChargeVnd() < 0)
            throw new BookingProblem("INVALID_REQUEST");
        var b = owned(passenger, bookingId, false);
        if (b.status() == BookingStatus.Cancelled) return result(b.id());
        tripPort().lockForCancellation(b.trip());
        b = owned(passenger, bookingId, true);
        bookings.lockCancellationTickets(b.id());
        if (b.status() == BookingStatus.Cancelled) return result(b.id());
        var quote = evaluate(b);
        if (b.status() != confirmation.expectedBookingStatus() || quote.refundAmountVnd() != confirmation.expectedRefundAmountVnd()
                || quote.cancellationChargeVnd() != confirmation.expectedCancellationChargeVnd())
            throw new BookingProblem("CANCELLATION_PREVIEW_CHANGED");
        check(b, quote, now());
        Instant cancelledAt = now();
        bookings.cancel(b, "Passenger", passenger, "PASSENGER_CANCELLATION", quote.paidFareAmountVnd(), quote.refundAmountVnd(), cancelledAt);
        if (quote.refundAmountVnd() > 0) payments.ensureRefundObligation(b.id(), b.fulfilledBy(), quote.refundAmountVnd(),
                "PASSENGER_CANCELLATION", cancelledAt, autoRefund);
        check(b, quote, now());
        return result(b.id());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public BookingOperationsPort.OperatorCancellationResult cancelForOperatorTripCancellation(UUID tripId, String reason, OperatorRequester requester) {
        if (TransactionSynchronizationManager.isCurrentTransactionReadOnly())
            throw new IllegalTransactionStateException("Operator cancellation requires a write transaction");
        if (requester == null || !requester.authenticated() || requester.accountId() == null) throw new BookingProblem("UNAUTHENTICATED");
        if (!"STAFF".equals(requester.role())) throw new BookingProblem("ACCESS_DENIED");
        if (tripId == null || reason == null || reason.isBlank()) throw new BookingProblem("INVALID_REQUEST");
        var port = tripPort();
        port.lockForCancellation(tripId);
        if (port.status(tripId) != TripStatus.Cancelled) throw new BookingProblem("CANCELLATION_NOT_ALLOWED");
        var result = cancelAffectedBookings(tripId, requester.accountId(), reason.strip(), now());
        return new BookingOperationsPort.OperatorCancellationResult(tripId, Math.toIntExact(result.changedBookingCount()),
                Math.toIntExact(result.invalidatedTicketCount()), Math.toIntExact(result.releasedAllocationCount()));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public BookingOperatorCancellationPort.OperatorCancellationResult cancelForOperator(
            UUID tripId, UUID operationId, OperatorCancellationContext context, Instant asOf) {
        Objects.requireNonNull(operationId);
        tripOperations.lockTrip(tripId);
        if (tripOperations.readExistingBookingTripAfterLock(tripId, asOf).status() != TripStatus.Cancelled) {
            throw new BookingProblem("CANCELLATION_NOT_ALLOWED");
        }
        return cancelAffectedBookings(tripId, context.authenticatedStaffId(), context.reason(), asOf);
    }

    private BookingOperatorCancellationPort.OperatorCancellationResult cancelAffectedBookings(
            UUID tripId, UUID staffId, String reason, Instant asOf) {
        int refunds = 0;
        int cancelled = 0;
        int tickets = 0;
        int allocations = 0;
        for (UUID id : bookings.operatorCancellationCandidates(tripId)) {
            var b = bookings.cancellationBooking(id, true);
            if (b.status() != BookingStatus.Pending && b.status() != BookingStatus.Confirmed) continue;
            bookings.lockCancellationTickets(id);
            var seats = seats(b);
            long fare = paidFare(b, seats);
            var changed = bookings.cancel(b, "Operator", staffId, reason, fare, fare, asOf);
            if (fare > 0) refunds += payments.ensureRefundObligation(id, b.fulfilledBy(), fare, "OPERATOR_CANCELLATION", asOf);
            cancelled++;
            tickets += changed.tickets();
            allocations += changed.allocations();
        }
        return new BookingOperatorCancellationPort.OperatorCancellationResult(cancelled, tickets, allocations, refunds);
    }


    private Preview evaluate(CancellationBooking b) {
        var seats = seats(b);
        if (b.status() == BookingStatus.Cancelled) {
            var previous = result(b.id());
            return new Preview(b.id(), b.reference(), b.status(), now(), b.boardingTime(), seats, false, List.of("ALREADY_CANCELLED"),
                    previous.paidFareAmountVnd(), previous.refundAmountVnd(), previous.cancellationChargeVnd());
        }
        Instant boarding = b.boardingTime();
        if (b.status() == BookingStatus.Confirmed) {
            var facts = tripPort().getCancellationFacts(b.trip(), b.boardingStop());
            if (facts == null || !b.trip().equals(facts.tripId()) || !b.boardingStop().equals(facts.boardingStopId()) || facts.boardingTime() == null)
                throw unavailable();
            boarding = facts.boardingTime();
        }
        long paid = paidFare(b, seats);
        long refund = CancellationPolicy.passengerRefund(paid);
        Instant asOf = now();
        var reasons = CancellationPolicy.reasons(b.status(), b.expiresAt(), boarding, checkedIn(seats), asOf);
        return new Preview(b.id(), b.reference(), b.status(), asOf, boarding, seats, reasons.isEmpty(), reasons, paid, refund, paid - refund);
    }


    private long paidFare(CancellationBooking b, List<CancellationSeat> seats) {
        if (b.status() != BookingStatus.Confirmed) {
            if (b.fulfilledBy() != null || seats.stream().anyMatch(s -> s.ticketStatus() != null)) throw unavailable();
            return 0;
        }
        var source = b.fulfilledBy() == null ? null : payments.verifiedFulfilment(b.id(), b.fulfilledBy());
        if (source == null || source.amount() != b.amount() || seats.stream().anyMatch(s -> !List.of("Valid", "CheckedIn").contains(Objects.toString(s.ticketStatus(), ""))))
            throw unavailable();
        return source.amount();
    }


    private List<CancellationSeat> seats(CancellationBooking b) {
        var seats = bookings.cancellationSeats(b.id());
        if (seats.isEmpty() || seats.size() > 6) throw unavailable();
        try {
            long total = 0;
            for (var seat : seats) {
                if (seat.label() == null || seat.label().isBlank()) throw unavailable();
                total = Math.addExact(total, seat.fareAmountVnd());
            }
            if (total != b.amount()) throw unavailable();
        } catch (ArithmeticException failure) { throw unavailable(); }
        return seats;
    }


    private void check(CancellationBooking b, Preview quote, Instant asOf) {
        if (!CancellationPolicy.reasons(b.status(), b.expiresAt(), quote.boardingTime(), checkedIn(quote.seats()), asOf).isEmpty())
            throw new BookingProblem("CANCELLATION_NOT_ALLOWED");
    }

    private boolean checkedIn(List<CancellationSeat> seats) { return seats.stream().anyMatch(s -> "CheckedIn".equals(s.ticketStatus())); }

    private Result result(UUID booking) {
        var saved = bookings.cancellation(booking);
        if (saved == null) throw unavailable();
        var refunds = payments.refunds(booking);
        String status = "NotRequired";
        if (!refunds.isEmpty()) {
            if (refunds.stream().anyMatch(r -> r.status().equals("Failed"))) status = "Failed";
            else if (refunds.stream().anyMatch(r -> r.status().equals("Pending"))) status = "Pending";
            else status = "Completed";
        }
        return new Result(booking, BookingStatus.Cancelled, saved.cancellationId(), saved.cancelledAt(), saved.source(),
                saved.paidFareAmountVnd(), saved.refundAmountVnd(), saved.cancellationChargeVnd(), status, refunds);
    }

    private CancellationBooking owned(UUID account, UUID id, boolean lock) {
        var b = bookings.cancellationBooking(id, lock);
        if (b == null || !b.passenger().equals(account)) throw new BookingProblem("BOOKING_NOT_FOUND");
        return b;
    }

    private BookingInputs.CancellationTrips tripPort() {
        var port = trips.getIfAvailable();
        if (port == null) throw unavailable();
        return port;
    }

    private static BookingProblem unavailable() { return new BookingProblem("CANCELLATION_UNAVAILABLE"); }

    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
}
