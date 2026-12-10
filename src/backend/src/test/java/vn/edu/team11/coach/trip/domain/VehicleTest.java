package vn.edu.team11.coach.trip.domain;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VehicleTest {
    private final VehicleLayoutTemplate seated29 = VehicleTemplateCatalog.findByCode("SEATED_29").orElseThrow();
    private final VehicleLayoutTemplate seated45 = VehicleTemplateCatalog.findByCode("SEATED_45").orElseThrow();
    private final VehicleLayoutTemplate sleeper34 = VehicleTemplateCatalog.findByCode("SLEEPER_34").orElseThrow();

    @Test
    void createsVehicleWithTemplateDerivedCapacityAndVehicleOwnedSeatIdentities() {
        UUID vehicleId = UUID.randomUUID();
        Vehicle vehicle = Vehicle.create(vehicleId, "BUS-29", "29A-12345", seated29);

        assertThat(vehicle.vehicleId()).isEqualTo(vehicleId);
        assertThat(vehicle.templateCode()).isEqualTo("SEATED_29");
        assertThat(vehicle.capacity()).isEqualTo(29);
        assertThat(vehicle.active()).isTrue();
        assertThat(vehicle.hasBeenAssignedToTrip()).isFalse();
        assertThat(vehicle.seatLayoutId()).isNotNull();
        assertThat(vehicle.physicalSeats()).hasSize(29)
                .allSatisfy(seat -> assertThat(seat.vehicleId()).isEqualTo(vehicleId));
        assertThat(vehicle.physicalSeats().stream().map(PhysicalSeat::physicalSeatId))
                .doesNotHaveDuplicates();
        assertThat(vehicle.physicalSeats().stream().map(PhysicalSeat::position))
                .containsExactlyInAnyOrderElementsOf(seated29.seatPositions());
    }

    @Test
    void separateVehiclesReceiveDistinctLayoutAndPhysicalSeatIds() {
        Vehicle first = Vehicle.create(UUID.randomUUID(), "BUS-1", "29A-00001", seated29);
        Vehicle second = Vehicle.create(UUID.randomUUID(), "BUS-2", "29A-00002", seated29);

        assertThat(second.seatLayoutId()).isNotEqualTo(first.seatLayoutId());
        assertThat(second.physicalSeats()).extracting(PhysicalSeat::physicalSeatId)
                .doesNotContainAnyElementsOf(first.physicalSeats().stream()
                        .map(PhysicalSeat::physicalSeatId).toList());
    }

    @Test
    void metadataUpdatePreservesLayoutAndPhysicalSeatIdentities() {
        Vehicle original = Vehicle.create(UUID.randomUUID(), "BUS-OLD", "29A-00001", seated29);
        Vehicle updated = original.updateMetadata("BUS-NEW", "29A-00002");

        assertThat(updated.vehicleCode()).isEqualTo("BUS-NEW");
        assertThat(updated.licensePlate()).isEqualTo("29A-00002");
        assertThat(updated.seatLayoutId()).isEqualTo(original.seatLayoutId());
        assertThat(updated.physicalSeats()).isEqualTo(original.physicalSeats());
        assertThat(updated.template()).isSameAs(original.template());
    }

    @Test
    void templateChangeBeforeAssignmentCreatesNewVehicleSpecificLayoutAndSeats() {
        Vehicle original = Vehicle.create(UUID.randomUUID(), "BUS-1", "29A-00001", seated29);
        Vehicle changed = original.changeTemplate(seated45);

        assertThat(changed.templateCode()).isEqualTo("SEATED_45");
        assertThat(changed.capacity()).isEqualTo(45);
        assertThat(changed.seatLayoutId()).isNotEqualTo(original.seatLayoutId());
        assertThat(changed.physicalSeats()).hasSize(45)
                .extracting(PhysicalSeat::vehicleId).containsOnly(original.vehicleId());
        assertThat(changed.physicalSeats()).extracting(PhysicalSeat::physicalSeatId)
                .doesNotContainAnyElementsOf(original.physicalSeats().stream()
                        .map(PhysicalSeat::physicalSeatId).toList());
        assertThat(original.templateCode()).isEqualTo("SEATED_29");
        assertThat(original.capacity()).isEqualTo(29);
    }

    @Test
    void templateChangeAfterTripAssignmentIsRejected() {
        Vehicle assigned = Vehicle.create(UUID.randomUUID(), "BUS-1", "29A-00001", seated29)
                .markAssignedToTrip();

        assertThatThrownBy(() -> assigned.changeTemplate(seated45))
                .isInstanceOf(IllegalStateException.class);
        assertThat(assigned.capacity()).isEqualTo(29);
        assertThat(assigned.seatLayoutId()).isNotNull();
    }

    @Test
    void assignedVehicleAcceptsNoOpTemplateChangeWithoutReplacingSeatIdentities() {
        Vehicle assigned = Vehicle.create(UUID.randomUUID(), "BUS-1", "29A-00001", seated29)
                .markAssignedToTrip();
        UUID seatLayoutId = assigned.seatLayoutId();
        List<UUID> physicalSeatIds = assigned.physicalSeats().stream()
                .map(PhysicalSeat::physicalSeatId)
                .toList();

        Vehicle unchanged = assigned.changeTemplate(seated29);

        assertThat(unchanged).isSameAs(assigned);
        assertThat(unchanged.seatLayoutId()).isEqualTo(seatLayoutId);
        assertThat(unchanged.physicalSeats()).extracting(PhysicalSeat::physicalSeatId)
                .containsExactlyElementsOf(physicalSeatIds);
    }

    @Test
    void assignmentIsMonotonicAndCannotBeMadeWhileInactive() {
        Vehicle active = Vehicle.create(UUID.randomUUID(), "BUS-1", "29A-00001", seated29);
        Vehicle assigned = active.markAssignedToTrip();

        assertThat(assigned.hasBeenAssignedToTrip()).isTrue();
        assertThat(assigned.markAssignedToTrip()).isSameAs(assigned);
        assertThatThrownBy(() -> active.deactivate().markAssignedToTrip())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void activationTransitionsRejectRepeatedOperationsAndPreserveAssignedSeats() {
        Vehicle assigned = Vehicle.create(UUID.randomUUID(), "BUS-1", "29A-00001", sleeper34)
                .markAssignedToTrip();
        Vehicle inactive = assigned.deactivate();

        assertThat(inactive.active()).isFalse();
        assertThat(inactive.hasBeenAssignedToTrip()).isTrue();
        assertThat(inactive.seatLayoutId()).isEqualTo(assigned.seatLayoutId());
        assertThat(inactive.physicalSeats()).isEqualTo(assigned.physicalSeats());
        assertThat(inactive.activate().active()).isTrue();
        assertThatThrownBy(inactive::deactivate).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(assigned::activate).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsVehicleWithMissingDuplicateOrForeignPhysicalSeats() {
        Vehicle vehicle = Vehicle.create(UUID.randomUUID(), "BUS-1", "29A-00001", seated29);
        List<PhysicalSeat> missingSeat = vehicle.physicalSeats().subList(1, vehicle.capacity());
        assertThatThrownBy(() -> copyVehicle(vehicle, missingSeat))
                .isInstanceOf(IllegalArgumentException.class);

        List<PhysicalSeat> duplicateId = new ArrayList<>(vehicle.physicalSeats());
        PhysicalSeat first = duplicateId.getFirst();
        PhysicalSeat second = duplicateId.get(1);
        duplicateId.set(1, new PhysicalSeat(first.physicalSeatId(), vehicle.vehicleId(),
                second.seatCode(), second.deck(), second.row(), second.column()));
        assertThatThrownBy(() -> copyVehicle(vehicle, duplicateId))
                .isInstanceOf(IllegalArgumentException.class);

        List<PhysicalSeat> foreignSeat = new ArrayList<>(vehicle.physicalSeats());
        first = foreignSeat.getFirst();
        foreignSeat.set(0, new PhysicalSeat(first.physicalSeatId(), UUID.randomUUID(),
                first.seatCode(), first.deck(), first.row(), first.column()));
        assertThatThrownBy(() -> copyVehicle(vehicle, foreignSeat))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsDuplicateLayoutIdentityWhenSeatsDoNotMatchTemplate() {
        Vehicle vehicle = Vehicle.create(UUID.randomUUID(), "BUS-1", "29A-00001", seated29);
        List<PhysicalSeat> duplicatedPosition = new ArrayList<>(vehicle.physicalSeats());
        PhysicalSeat first = duplicatedPosition.getFirst();
        PhysicalSeat second = duplicatedPosition.get(1);
        duplicatedPosition.set(1, new PhysicalSeat(second.physicalSeatId(), vehicle.vehicleId(),
                second.seatCode(), first.deck(), first.row(), first.column()));

        assertThatThrownBy(() -> copyVehicle(vehicle, duplicatedPosition))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new HashSet<>(vehicle.physicalSeats().stream()
                .map(PhysicalSeat::position).toList())).hasSize(vehicle.capacity());
    }

    @Test
    void rejectsBlankVehicleMetadata() {
        UUID vehicleId = UUID.randomUUID();
        assertThatThrownBy(() -> Vehicle.create(vehicleId, " ", "29A-00001", seated29))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Vehicle.create(vehicleId, "BUS-1", "\t", seated29))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static Vehicle copyVehicle(Vehicle source, List<PhysicalSeat> seats) {
        return new Vehicle(source.vehicleId(), source.vehicleCode(), source.licensePlate(),
                source.template(), source.seatLayoutId(), seats, source.active(),
                source.hasBeenAssignedToTrip());
    }
}
