package vn.edu.team11.coach.booking.infrastructure;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import vn.edu.team11.coach.booking.contract.BookingInputs.HistoryTrips;
import vn.edu.team11.coach.booking.contract.BookingInputs.Journey;
import vn.edu.team11.coach.booking.contract.BookingInputs.JourneyKey;
import vn.edu.team11.coach.booking.contract.BookingReadException;
import vn.edu.team11.coach.trip.contract.TripHistoryKey;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;

@Component
public class TripBookingHistoryAdapter implements HistoryTrips {
    private final TripQueryPort trips;

    public TripBookingHistoryAdapter(TripQueryPort trips) {
        this.trips = trips;
    }

    @Override
    public Map<JourneyKey, Journey> getHistoryFacts(List<JourneyKey> journeys) {
        var keys = journeys.stream().map(key -> new TripHistoryKey(
                key.tripId(), key.fromStopId(), key.toStopId())).toList();
        try {
            var facts = trips.getHistoryFacts(keys);
            Map<JourneyKey, Journey> result = new HashMap<>();
            for (var key : journeys) {
                var tripKey = new TripHistoryKey(key.tripId(), key.fromStopId(), key.toStopId());
                var fact = facts.get(tripKey);
                if (fact != null && tripKey.equals(fact.key())) {
                    result.put(key, new Journey(key, fact.routeName(), fact.fromStopName(), fact.toStopName()));
                }
            }
            return Map.copyOf(result);
        } catch (TripQueryException failure) {
            throw new BookingReadException("BOOKING_HISTORY_UNAVAILABLE");
        }
    }
}
