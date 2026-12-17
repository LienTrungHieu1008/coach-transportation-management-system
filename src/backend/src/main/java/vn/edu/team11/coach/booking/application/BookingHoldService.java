package vn.edu.team11.coach.booking.application;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.domain.BookingSelection;
import vn.edu.team11.coach.booking.domain.BookingStatus;
import vn.edu.team11.coach.booking.domain.SeatAllocationService;
import vn.edu.team11.coach.booking.domain.Segment;
import vn.edu.team11.coach.booking.infrastructure.BookingRepository;
import vn.edu.team11.coach.trip.contract.LayoutSeat;
import vn.edu.team11.coach.trip.contract.TripStatus;

@Service
public class BookingHoldService {
    private static final Duration HOLD_DURATION = Duration.ofMinutes(10);
    private final BookingRepository repository;
    private final ObjectProvider<BookingInputs.Trips> trips;
    private final ObjectProvider<BookingInputs.Passengers> passengers;
    private final Clock clock;

    public BookingHoldService(BookingRepository repository, ObjectProvider<BookingInputs.Trips> trips,
                              ObjectProvider<BookingInputs.Passengers> passengers,
                              @Qualifier("bookingClock") Clock clock) {
        this.repository = repository;
        this.trips = trips;
        this.passengers = passengers;
        this.clock = clock;
    }

    //xem trước thì chưa giữ ghế.
    @Transactional(readOnly = true, propagation = Propagation.REQUIRED, isolation = Isolation.REPEATABLE_READ)
    public Preview preview(UUID passengerId, BookingSelection selection) {
        var contact = contact(passengerId);
        requireContactDetails(contact);
        Instant asOf = now();
        var facts = verifiedFacts(selection, null, asOf);
        var seats = availableSeats(selection, facts, asOf);
        return new Preview(selection.tripId(), selection.fromStopId(), selection.toStopId(), facts.boardingTime(),
                facts.alightingTime(), contact.fullName(), contact.email(), contact.phone(), seats,
                total(facts, seats.size()), asOf);
    }

    //khóa
    @Transactional(propagation = Propagation.REQUIRED, isolation = Isolation.READ_COMMITTED)
    public Creation create(UUID passengerId, BookingSelection selection, long expectedTotalAmountVnd, UUID key) {
        if (key == null) {
            throw new BookingProblem("INVALID_REQUEST");
        }
        String hash = selection.payloadHash(expectedTotalAmountVnd);
        contact(passengerId);
        var existing = repository.findCreation(passengerId, key);
        if (existing != null) {
            return replay(existing, hash);
        }
        UUID expectedVehicleId = tripAccess().lockForBooking(selection.tripId());
        existing = repository.findCreation(passengerId, key);
        if (existing != null) {
            return replay(existing, hash);
        }
        Instant asOf = now();
        var facts = verifiedFacts(selection, expectedVehicleId, asOf);
        var contact = contact(passengerId);
        requireContactDetails(contact);
        long total = total(facts, selection.seats().size());
        if (total != expectedTotalAmountVnd) {
            throw new BookingProblem("PRICE_CHANGED");
        }
        availableSeats(selection, facts, asOf);
        Instant createdAt = now();
        if (!createdAt.isBefore(facts.seatFacts().bookingClosesAt())) {
            throw new BookingProblem("TRIP_NOT_BOOKABLE");
        }
        var id = UUID.randomUUID();
        Instant expiresAt = createdAt.plus(HOLD_DURATION);
        var command = new BookingRepository.PendingBooking(id, passengerId, key, hash, selection, facts, contact,
                createdAt, expiresAt);
        if (!repository.insertPending(command)) {
            existing = repository.findCreation(passengerId, key);
            if (existing == null) {
                throw new BookingProblem("BOOKING_UNAVAILABLE");
            }
            return replay(existing, hash);
        }
        return new Creation(new Confirmation(id, BookingRepository.reference(id), BookingStatus.Pending,
                total, createdAt, expiresAt), true);
    }

    private BookingInputs.Contact contact(UUID passengerId) {
        if (passengerId == null) {
            throw new BookingProblem("UNAUTHENTICATED");
        }
        var port = passengers.getIfAvailable();
        if (port == null) {
            throw new BookingProblem("BOOKING_UNAVAILABLE");
        }
        var contact = port.getContact(passengerId);
        if (contact == null) throw new BookingProblem("UNAUTHENTICATED");
        if (!passengerId.equals(contact.accountId())) {
            throw new BookingProblem("BOOKING_UNAVAILABLE");
        }
        if (!contact.active()) {
            throw new BookingProblem("ACCOUNT_DISABLED");
        }
        if (!"PASSENGER".equals(contact.role())) {
            throw new BookingProblem("ACCESS_DENIED");
        }
        return contact;
    }

    private void requireContactDetails(BookingInputs.Contact contact) {
        if (blank(contact.fullName()) || blank(contact.email()) || blank(contact.phone())) {
            throw new BookingProblem("CONTACT_DETAILS_INCOMPLETE");
        }
    }

    private BookingInputs.Trips tripAccess() {
        var port = trips.getIfAvailable();
        if (port == null) {
            throw new BookingProblem("BOOKING_UNAVAILABLE");
        }
        return port;
    }

    private BookingInputs.TripFacts verifiedFacts(BookingSelection selection, UUID expectedVehicleId, Instant asOf) {
        var facts = tripAccess().getBookingFacts(selection.tripId(), expectedVehicleId,
                selection.fromStopId(), selection.toStopId(),
                selection.seats().stream().map(BookingSelection.Seat::physicalSeatId).toList(), asOf);
        var seatFacts = facts == null ? null : facts.seatFacts();
        if (seatFacts == null || !selection.tripId().equals(seatFacts.tripId())
                || !selection.fromStopId().equals(seatFacts.fromStopId())
                || !selection.toStopId().equals(seatFacts.toStopId()) || !asOf.equals(seatFacts.asOf())
                || facts.boardingTime() == null || facts.alightingTime() == null
                || !facts.boardingTime().isBefore(facts.alightingTime()) || facts.fareAmountVndPerSeat() < 0) {
            throw new BookingProblem("BOOKING_UNAVAILABLE");
        }
        if (seatFacts.status() != TripStatus.Scheduled || !asOf.isBefore(seatFacts.bookingClosesAt())) {
            throw new BookingProblem("TRIP_NOT_BOOKABLE");
        }
        return facts;
    }

    private List<PreviewSeat> availableSeats(BookingSelection selection, BookingInputs.TripFacts facts, Instant asOf) {
        var verified = facts.seatFacts();
        var layout = verified.seatLayout().seats();
        var labels = layout.stream().collect(Collectors.toMap(LayoutSeat::physicalSeatId, LayoutSeat::label));
        if (selection.seats().stream().anyMatch(seat -> !labels.containsKey(seat.physicalSeatId()))) {
            throw new BookingProblem("SEAT_NOT_IN_LAYOUT");
        }
        var segment = new Segment(verified.fromStopIndex(), verified.toStopIndex());
        var candidates = repository.findCandidates(selection.tripId(), segment);
        if (candidates == null || candidates.stream().anyMatch(row -> row == null
                || !selection.tripId().equals(row.tripId()) || !labels.containsKey(row.physicalSeatId())
                || !segment.overlaps(row.segment()))) {
            throw new BookingProblem("BOOKING_UNAVAILABLE");
        }
        var states = new SeatAllocationService().getAvailability(selection.tripId(), segment,
                layout.stream().map(LayoutSeat::physicalSeatId).toList(), candidates, asOf);
        var requested = selection.seats().stream().map(BookingSelection.Seat::physicalSeatId).collect(Collectors.toSet());
        if (states.stream().anyMatch(state -> requested.contains(state.physicalSeatId())
                && state.status() != SeatAllocationService.SeatStatus.FREE)) {
            throw new BookingProblem("SEAT_CONFLICT");
        }
        return selection.seats().stream().map(seat -> new PreviewSeat(seat.physicalSeatId(),
                labels.get(seat.physicalSeatId()), seat.travellerName(), facts.fareAmountVndPerSeat())).toList();
    }

    private long total(BookingInputs.TripFacts facts, int seats) {
        try {
            return Math.multiplyExact(facts.fareAmountVndPerSeat(), seats);
        } catch (ArithmeticException failure) {
            throw new BookingProblem("BOOKING_UNAVAILABLE");
        }
    }

    private Creation replay(BookingRepository.StoredCreation existing, String hash) {
        if (!hash.equals(existing.payloadHash())) {
            throw new BookingProblem("IDEMPOTENCY_CONFLICT");
        }
        return new Creation(new Confirmation(existing.bookingId(), existing.bookingReference(), existing.status(),
                existing.totalAmountVnd(), now(), existing.expiresAt()), false);
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    public record PreviewSeat(UUID physicalSeatId, String label, String travellerName, long fareAmountVnd) {}
    public record Preview(UUID tripId, UUID fromStopId, UUID toStopId, Instant boardingTime, Instant alightingTime,
                          String contactFullName, String contactEmail, String contactPhone,
                          List<PreviewSeat> seats, long totalAmountVnd, Instant serverTime) {}
    public record Confirmation(UUID bookingId, String bookingReference, BookingStatus status,
                               long totalAmountVnd, Instant serverTime, Instant expiresAt) {}
    public record Creation(Confirmation booking, boolean created) {}
}
