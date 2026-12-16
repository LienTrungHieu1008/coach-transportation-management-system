package vn.edu.team11.coach.trip.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import vn.edu.team11.coach.trip.domain.Vehicle;
import vn.edu.team11.coach.trip.domain.VehicleTemplateCatalog;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class VehicleManagementServiceTest {
    private final VehicleRepository repository = mock(VehicleRepository.class);
    private final VehicleManagementService service = new VehicleManagementService(repository);

    @Test
    void createsCanonicalPlateAndServerOwnedSeats() {
        Vehicle vehicle = service.create("  Bus-1.  ", " 29a-123.45 ", "SEATED_29");
        assertThat(vehicle.vehicleCode()).isEqualTo("Bus-1.");
        assertThat(vehicle.licensePlate()).isEqualTo("29A-123.45");
        assertThat(vehicle.physicalSeats()).hasSize(29);
        verify(repository).insert(vehicle, "Ghế ngồi");
    }

    @Test
    void patchTrimsCodeWithoutChangingCaseOrPunctuation() {
        Vehicle original = assignedVehicle();
        UUID id = original.vehicleId();
        when(repository.findByIdForUpdate(id)).thenReturn(Optional.of(original));
        when(repository.updateMetadata(id, "Bus-2.", original.licensePlate())).thenReturn(true);

        Vehicle updated = service.patch(id, "  Bus-2.  ", null, null, null);

        assertThat(updated.vehicleCode()).isEqualTo("Bus-2.");
        verify(repository).updateMetadata(id, "Bus-2.", original.licensePlate());
    }

    @Test
    void rejectsCodeThatIsBlankAfterTrimming() {
        assertThatThrownBy(() -> service.create("  \t  ", "29A-123.45", "SEATED_29"))
                .isInstanceOfSatisfying(VehicleManagementFailure.class, error -> {
                    assertThat(error.code()).isEqualTo(VehicleManagementFailure.Code.INVALID_REQUEST);
                    assertThat(error.field()).isEqualTo("vehicleCode");
                });
        Vehicle original = assignedVehicle();
        when(repository.findByIdForUpdate(original.vehicleId())).thenReturn(Optional.of(original));
        assertThatThrownBy(() -> service.patch(original.vehicleId(), "  ", null, null, null))
                .isInstanceOfSatisfying(VehicleManagementFailure.class, error -> {
                    assertThat(error.code()).isEqualTo(VehicleManagementFailure.Code.INVALID_REQUEST);
                    assertThat(error.field()).isEqualTo("vehicleCode");
                });
        verify(repository).findByIdForUpdate(original.vehicleId());
        verifyNoMoreInteractions(repository);
    }

    @Test
    void sameTemplateAndDeactivationKeepAssignedSeatIdentities() {
        Vehicle original = assignedVehicle();
        UUID id = original.vehicleId();
        when(repository.findByIdForUpdate(id)).thenReturn(Optional.of(original));
        when(repository.updateActivation(id, false)).thenReturn(true);
        Vehicle updated = service.patch(id, null, null, false, original.templateCode());
        assertThat(updated.active()).isFalse();
        assertThat(updated.physicalSeats()).isEqualTo(original.physicalSeats());
        assertThat(updated.seatLayoutId()).isEqualTo(original.seatLayoutId());
        verify(repository).findByIdForUpdate(id);
        verify(repository).updateActivation(id, false);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void rejectsAssignedLayoutChangeAndDeletionBeforeWriting() {
        Vehicle original = assignedVehicle();
        UUID id = original.vehicleId();
        when(repository.findByIdForUpdate(id)).thenReturn(Optional.of(original));
        assertThatThrownBy(() -> service.patch(id, "NEW", null, null, "LIMO_16"))
                .isInstanceOfSatisfying(VehicleManagementFailure.class,
                        error -> assertThat(error.code()).isEqualTo(VehicleManagementFailure.Code.VEHICLE_LAYOUT_IMMUTABLE));
        assertThatThrownBy(() -> service.delete(id))
                .isInstanceOfSatisfying(VehicleManagementFailure.class,
                        error -> assertThat(error.code()).isEqualTo(VehicleManagementFailure.Code.VEHICLE_REFERENCED));
        verify(repository, times(2)).findByIdForUpdate(id);
        verifyNoMoreInteractions(repository);
    }

    @Test
    void rejectsCanonicalCollisionWithLegacyPlate() {
        when(repository.findSummaries()).thenReturn(List.of(new VehicleRepository.VehicleSummary(
                UUID.randomUUID(), "OLD", " 29a-123.45 ", "LEGACY", 6, true, false)));
        assertThatThrownBy(() -> service.create("NEW", "29A-123.45", "SEATED_29"))
                .isInstanceOfSatisfying(VehicleManagementFailure.class, error ->
                        assertThat(error.code()).isEqualTo(VehicleManagementFailure.Code.VEHICLE_LICENSE_PLATE_CONFLICT));
        verify(repository).findSummaries();
        verifyNoMoreInteractions(repository);
    }

    @Test
    void rejectsNormalizedCollisionWithLegacyCode() {
        when(repository.findSummaries()).thenReturn(List.of(new VehicleRepository.VehicleSummary(
                UUID.randomUUID(), "  Bus-1.  ", "LEGACY-01", "LEGACY", 6, true, false)));
        assertThatThrownBy(() -> service.create("Bus-1.", "NEW-01", "SEATED_29"))
                .isInstanceOfSatisfying(VehicleManagementFailure.class, error -> {
                    assertThat(error.code()).isEqualTo(VehicleManagementFailure.Code.INVALID_REQUEST);
                    assertThat(error.field()).isEqualTo("vehicleCode");
                });
        verify(repository).findSummaries();
        verifyNoMoreInteractions(repository);
    }

    private static Vehicle assignedVehicle() {
        return Vehicle.create(UUID.randomUUID(), "BUS", "29A-123.45",
                VehicleTemplateCatalog.findByCode("SEATED_29").orElseThrow()).markAssignedToTrip();
    }
}
