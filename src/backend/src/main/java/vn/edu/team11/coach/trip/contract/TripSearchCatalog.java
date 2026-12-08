package vn.edu.team11.coach.trip.contract;

import java.util.List;
import java.util.UUID;

public record TripSearchCatalog(List<Stop> stops, List<String> vehicleTypes) {
    public TripSearchCatalog {
        stops = List.copyOf(stops);
        vehicleTypes = List.copyOf(vehicleTypes);
    }
    public record Stop(UUID id, String name) { }
}
