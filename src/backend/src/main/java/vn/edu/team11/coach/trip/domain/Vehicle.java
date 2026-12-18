package vn.edu.team11.coach.trip.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

public record Vehicle(UUID vehicleId, String vehicleCode, String licensePlate,
                      VehicleLayoutTemplate template, UUID seatLayoutId,
                      List<PhysicalSeat> physicalSeats, boolean active,
                      boolean hasBeenAssignedToTrip) {
    public Vehicle {
        Objects.requireNonNull(vehicleId, "vehicleId");
        requireText(vehicleCode, "vehicleCode");
        requireText(licensePlate, "licensePlate");
        Objects.requireNonNull(template, "template");
        Objects.requireNonNull(seatLayoutId, "seatLayoutId");
        Objects.requireNonNull(physicalSeats, "physicalSeats");
        physicalSeats = List.copyOf(physicalSeats);

        if (physicalSeats.size() != template.capacity()) {
            throw new IllegalArgumentException("Physical seat count must match template capacity");
        }

        Set<UUID> physicalSeatIds = new HashSet<>();
        Set<SeatPosition> positions = new HashSet<>();
        for (PhysicalSeat physicalSeat : physicalSeats) {
            Objects.requireNonNull(physicalSeat, "physicalSeat");
            if (!vehicleId.equals(physicalSeat.vehicleId())) {
                throw new IllegalArgumentException("Physical seat belongs to another vehicle");
            }
            if (!physicalSeatIds.add(physicalSeat.physicalSeatId())) {
                throw new IllegalArgumentException("Duplicate physical seat ID");
            }
            if (!positions.add(physicalSeat.position())) {
                throw new IllegalArgumentException("Duplicate physical seat position");
            }
        }

        if (!positions.equals(new HashSet<>(template.seatPositions()))) {
            throw new IllegalArgumentException("Physical seats must match the vehicle template");
        }
    }

    public static Vehicle create(UUID vehicleId, String vehicleCode, String licensePlate,
                                 VehicleLayoutTemplate template) {
        Objects.requireNonNull(template, "template");
        return new Vehicle(vehicleId, vehicleCode, licensePlate, template, UUID.randomUUID(),
                createPhysicalSeats(vehicleId, template), true, false);
    }

    public String templateCode() {
        return template.templateCode();
    }

    public int capacity() {
        return template.capacity();
    }

    public Vehicle updateMetadata(String vehicleCode, String licensePlate) {
        return new Vehicle(vehicleId, vehicleCode, licensePlate, template, seatLayoutId,
                physicalSeats, active, hasBeenAssignedToTrip);
    }

    public Vehicle changeTemplate(VehicleLayoutTemplate newTemplate) {
        Objects.requireNonNull(newTemplate, "newTemplate");
        if (template.equals(newTemplate)) {
            return this;
        }
        if (hasBeenAssignedToTrip) {
            throw new IllegalStateException("Vehicle layout cannot change after Trip assignment");
        }
        return new Vehicle(vehicleId, vehicleCode, licensePlate, newTemplate, UUID.randomUUID(),
                createPhysicalSeats(vehicleId, newTemplate), active, false);
    }

    public Vehicle markAssignedToTrip() {
        if (!active) {
            throw new IllegalStateException("Inactive vehicle cannot be assigned to a Trip");
        }
        if (hasBeenAssignedToTrip) {
            return this;
        }
        return new Vehicle(vehicleId, vehicleCode, licensePlate, template, seatLayoutId,
                physicalSeats, active, true);
    }

    public Vehicle activate() {
        if (active) {
            throw new IllegalStateException("Vehicle is already active");
        }
        return new Vehicle(vehicleId, vehicleCode, licensePlate, template, seatLayoutId,
                physicalSeats, true, hasBeenAssignedToTrip);
    }

    public Vehicle deactivate() {
        if (!active) {
            throw new IllegalStateException("Vehicle is already inactive");
        }
        return new Vehicle(vehicleId, vehicleCode, licensePlate, template, seatLayoutId,
                physicalSeats, false, hasBeenAssignedToTrip);
    }

    private static List<PhysicalSeat> createPhysicalSeats(UUID vehicleId, VehicleLayoutTemplate template) {
        return template.seatPositions().stream()
                .map(position -> new PhysicalSeat(UUID.randomUUID(), vehicleId, position.seatCode(),
                        position.deck(), position.row(), position.column()))
                .toList();
    }

    private static void requireText(String value, String field) {
        Objects.requireNonNull(value, field);
        if (value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
    }
}
