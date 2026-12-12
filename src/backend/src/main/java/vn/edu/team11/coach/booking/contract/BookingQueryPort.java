package vn.edu.team11.coach.booking.contract;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Booking-owned reads. Requester is built by a trusted backend, never bound from JSON. */
public interface BookingQueryPort {
    /**
     * Must join the caller's read-only transaction and return one verified aggregate per requested Trip.
     * Retrieval/verification failures use BookingTicketRetrievalException; programming failures propagate normally.
     */
    @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
    Map<UUID, TripTicketCounts> getTicketCountsByTripIds(List<UUID> tripIds);
}
