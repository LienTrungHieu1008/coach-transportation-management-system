package vn.edu.team11.coach.trip.contract;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public interface BookingReviewTrips {
    List<UUID> onRoute(UUID routeId);
    List<BoardingStop> boardingOn(LocalDate travelDate);
    Map<UUID, Journey> describe(Collection<UUID> ids);

    record BoardingStop(UUID tripId, UUID stopId) { }
    record Journey(String routeName, Map<UUID, String> stopNames) { }
}
