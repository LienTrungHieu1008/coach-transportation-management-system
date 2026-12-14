package vn.edu.team11.coach.booking.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.stereotype.Component;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.trip.contract.LayoutSeat;
import vn.edu.team11.coach.trip.contract.NewSaleTripFacts;
import vn.edu.team11.coach.trip.contract.TripOperationsException;
import vn.edu.team11.coach.trip.contract.TripOperationsPort;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripSeatFacts;
import vn.edu.team11.coach.trip.contract.TripStatus;

/** Booking's production bridge to Trip-owned sale facts and lock protocol. */
@Component
public class TripBookingInputsAdapter implements BookingInputs.Trips, BookingInputs.PaymentTrips, BookingInputs.CancellationTrips {
    private final TripOperationsPort operations;
    private final TripQueryPort queries;

    public TripBookingInputsAdapter(TripOperationsPort operations, TripQueryPort queries) {
        this.operations = operations;
        this.queries = queries;
    }

    @Override
    public UUID lockForBooking(UUID tripId) {
        try {
            UUID vehicleId = operations.discoverAssignedVehicleId(tripId);
            operations.lockVehicle(vehicleId);
            operations.lockTrip(tripId);
            return vehicleId;
        } catch (TripOperationsException failure) {
            throw map(failure);
        } catch (IllegalTransactionStateException failure) {
            throw new BookingProblem("INTERNAL_ERROR");
        }
    }

    @Override
    public BookingInputs.TripFacts getBookingFacts(UUID tripId, UUID expectedVehicleId,
            UUID fromStopId, UUID toStopId, List<UUID> selectedSeatIds, Instant asOf) {
        try {
            NewSaleTripFacts sale = expectedVehicleId == null
                    ? operations.readNewSalePreview(tripId, fromStopId, toStopId, selectedSeatIds, asOf)
                    : operations.verifyNewSaleAfterLocks(tripId, expectedVehicleId,
                            fromStopId, toStopId, selectedSeatIds, asOf);
            TripSeatFacts layoutFacts = queries.getSeatAvailabilityFacts(tripId, fromStopId, toStopId, asOf);
            requireConsistent(sale, layoutFacts);
            return new BookingInputs.TripFacts(layoutFacts, sale.boardingTime(),
                    sale.alightingTime(), sale.segmentFareAmountVnd());
        } catch (TripOperationsException failure) {
            throw map(failure);
        } catch (IllegalTransactionStateException failure) {
            throw new BookingProblem("INTERNAL_ERROR");
        } catch (TripQueryException failure) {
            throw switch (failure.getCode()) {
                case TRIP_NOT_FOUND -> new BookingProblem("TRIP_NOT_FOUND");
                case STOP_NOT_SERVED -> new BookingProblem("STOP_NOT_SERVED");
                case INVALID_SEGMENT -> new BookingProblem("INVALID_SEGMENT");
                case INVALID_SEARCH_CRITERIA -> new BookingProblem("INTERNAL_ERROR");
                case TRIP_NOT_BOOKABLE -> new BookingProblem("TRIP_NOT_BOOKABLE");
                case ESSENTIAL_DATA_INCOMPLETE -> new BookingProblem("ESSENTIAL_DATA_INCOMPLETE");
                case TRIP_DATA_UNAVAILABLE -> new BookingProblem("BOOKING_UNAVAILABLE");
            };
        }
    }

    @Override
    public void lockForPayment(UUID tripId) {
        try {
            operations.lockTrip(tripId);
        } catch (TripOperationsException failure) {
            throw new BookingProblem("PAYMENT_UNAVAILABLE");
        }
    }

    @Override
    public TripStatus paymentStatus(UUID tripId) {
        try {
            return operations.readExistingBookingTripAfterLock(tripId, Instant.now()).status();
        } catch (TripOperationsException failure) {
            throw new BookingProblem("PAYMENT_UNAVAILABLE");
        }
    }

    @Override
    public void lockForCancellation(UUID tripId) {
        try {
            operations.lockTrip(tripId);
        } catch (TripOperationsException failure) {
            throw new BookingProblem("CANCELLATION_UNAVAILABLE");
        }
    }

    @Override
    public TripStatus status(UUID tripId) {
        try {
            return operations.readExistingBookingTripAfterLock(tripId, Instant.now()).status();
        } catch (TripOperationsException failure) {
            throw new BookingProblem("CANCELLATION_UNAVAILABLE");
        }
    }

    @Override
    public BookingInputs.CancellationFacts getCancellationFacts(UUID tripId, UUID boardingStopId) {
        try {
            Instant departure;
            if (TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
                departure = queries.getPublicTripFacts(tripId).stops().stream()
                        .filter(stop -> stop.id().equals(boardingStopId))
                        .findFirst().orElseThrow(() -> new BookingProblem("CANCELLATION_UNAVAILABLE"))
                        .plannedDepartureTime();
            } else {
                departure = operations.readExistingBookingTripAfterLock(tripId, Instant.now()).stops().stream()
                        .filter(stop -> stop.stopId().equals(boardingStopId))
                        .findFirst().orElseThrow(() -> new BookingProblem("CANCELLATION_UNAVAILABLE"))
                        .plannedDepartureTime();
            }
            return new BookingInputs.CancellationFacts(tripId, boardingStopId, departure);
        } catch (TripOperationsException | TripQueryException failure) {
            throw new BookingProblem("CANCELLATION_UNAVAILABLE");
        }
    }

    private static void requireConsistent(NewSaleTripFacts sale, TripSeatFacts layout) {
        if (!sale.tripId().equals(layout.tripId())
                || !sale.fromStopId().equals(layout.fromStopId())
                || !sale.toStopId().equals(layout.toStopId())
                || sale.fromStopIndex() != layout.fromStopIndex()
                || sale.toStopIndex() != layout.toStopIndex()
                || sale.status() != layout.status()
                || !sale.bookingClosesAt().equals(layout.bookingClosesAt())
                || !sale.asOf().equals(layout.asOf())
                || !sale.seatLayoutId().equals(layout.seatLayout().id())) {
            throw new BookingProblem("BOOKING_UNAVAILABLE");
        }
        Map<UUID, String> labels = layout.seatLayout().seats().stream()
                .collect(Collectors.toMap(LayoutSeat::physicalSeatId, LayoutSeat::label));
        if (sale.selectedSeats().stream().anyMatch(seat ->
                !seat.label().equals(labels.get(seat.physicalSeatId())))) {
            throw new BookingProblem("BOOKING_UNAVAILABLE");
        }
    }

    private static BookingProblem map(TripOperationsException failure) {
        return new BookingProblem(switch (failure.getCode()) {
            case TRIP_NOT_FOUND -> "TRIP_NOT_FOUND";
            case STOP_NOT_SERVED -> "STOP_NOT_SERVED";
            case INVALID_SEGMENT -> "INVALID_SEGMENT";
            case SEAT_NOT_ON_ASSIGNED_VEHICLE -> "SEAT_NOT_IN_LAYOUT";
            case TRIP_NOT_OPEN_FOR_NEW_SALE, VEHICLE_INACTIVE_FOR_NEW_SALE -> "TRIP_NOT_BOOKABLE";
            case VEHICLE_NOT_FOUND, ESSENTIAL_DATA_INCOMPLETE -> "ESSENTIAL_DATA_INCOMPLETE";
            case STALE_DISCOVERY, TRIP_DATA_UNAVAILABLE -> "BOOKING_UNAVAILABLE";
            case INVALID_TRANSACTION, LOCK_ORDER_VIOLATION -> "INTERNAL_ERROR";
        });
    }
}
