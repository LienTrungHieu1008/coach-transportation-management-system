package vn.edu.team11.coach.trip.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import vn.edu.team11.coach.trip.domain.Vehicle;

public interface VehicleRepository {
    Optional<Vehicle> findById(UUID vehicleId);

    Optional<Vehicle> findByIdForUpdate(UUID vehicleId);

    List<VehicleSummary> findSummaries();

    void insert(Vehicle vehicle, String vehicleType);

    boolean updateMetadata(UUID vehicleId, String vehicleCode, String licensePlate);

    boolean updateActivation(UUID vehicleId, boolean active);

    boolean replaceLayout(Vehicle vehicle, String vehicleType);

    boolean delete(UUID vehicleId);

    record VehicleSummary(UUID vehicleId, String vehicleCode, String licensePlate,
                          String templateCode, int capacity, boolean active,
                          boolean hasBeenAssignedToTrip) { }
}
