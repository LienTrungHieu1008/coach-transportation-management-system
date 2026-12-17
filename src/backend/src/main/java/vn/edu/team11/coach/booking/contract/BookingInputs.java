package vn.edu.team11.coach.booking.contract;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import vn.edu.team11.coach.trip.contract.TripSeatFacts;
import vn.edu.team11.coach.trip.contract.TripStatus;

/** Required inputs for P08/P09; production adapters must use the owners' published contracts. */
public final class BookingInputs {
    private BookingInputs() {}

    public interface Trips {
        /** Discovers and locks Vehicle, then Trip; returns the discovered assignment. */
        UUID lockForBooking(UUID tripId);

        TripFacts getBookingFacts(UUID tripId, UUID expectedVehicleId, UUID fromStopId,
                UUID toStopId, List<UUID> selectedSeatIds, Instant asOf);
    }

    public interface HistoryTrips {
        Map<JourneyKey, Journey> getHistoryFacts(List<JourneyKey> journeys);
    }

    public record JourneyKey(UUID tripId, UUID fromStopId, UUID toStopId) {}
    public record Journey(JourneyKey key, String routeName, String fromStopName, String toStopName) {}

    public interface Passengers {
        Contact getContact(UUID accountId);
    }

    public interface PaymentTrips {
        /** Locks Trip then Vehicle until commit; inactive Vehicle must not invalidate an existing hold. */
        void lockForPayment(UUID tripId);
        TripStatus paymentStatus(UUID tripId);
    }

    public interface CancellationTrips {
        void lockForCancellation(UUID tripId);
        TripStatus status(UUID tripId);
        CancellationFacts getCancellationFacts(UUID tripId, UUID boardingStopId);
    }

    public record CancellationFacts(UUID tripId, UUID boardingStopId, Instant boardingTime) {}

    public record TripFacts(TripSeatFacts seatFacts, Instant boardingTime, Instant alightingTime,
                            long fareAmountVndPerSeat) {}

    public record Contact(UUID accountId, String fullName, String email, String phone, boolean active, String role) {}
}
