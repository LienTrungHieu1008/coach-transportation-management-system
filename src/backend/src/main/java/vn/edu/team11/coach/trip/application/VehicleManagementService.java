package vn.edu.team11.coach.trip.application;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.team11.coach.trip.domain.Vehicle;
import vn.edu.team11.coach.trip.domain.VehicleLayoutTemplate;
import vn.edu.team11.coach.trip.domain.VehicleTemplateCatalog;

import static vn.edu.team11.coach.trip.application.VehicleManagementFailure.Code.*;

@Service
public class VehicleManagementService {
    private static final Map<String, String> VEHICLE_TYPES = Map.of(
            "SEATED_29", "Ghế ngồi", "SEATED_45", "Ghế ngồi",
            "LIMO_16", "Limousine", "SLEEPER_34", "Giường nằm");

    private final VehicleRepository repository;

    public VehicleManagementService(VehicleRepository repository) {
        this.repository = repository;
    }

    public List<TemplateOption> templates() {
        return VehicleTemplateCatalog.templates().stream()
                .map(template -> new TemplateOption(template, VEHICLE_TYPES.get(template.templateCode())))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<VehicleRepository.VehicleSummary> list() {
        return repository.findSummaries();
    }

    @Transactional(readOnly = true)
    public Vehicle detail(UUID vehicleId) {
        return repository.findById(vehicleId).orElseThrow(VehicleManagementService::notFound);
    }

    @Transactional
    public Vehicle create(String vehicleCode, String licensePlate, String templateCode) {
        String code = requiredText(vehicleCode, "vehicleCode").strip();
        String plate = canonicalPlate(requiredText(licensePlate, "licensePlate"));
        VehicleLayoutTemplate template = template(templateCode);
        ensureAvailable(code, plate, null, true, true);
        Vehicle vehicle = Vehicle.create(UUID.randomUUID(), code, plate, template);
        repository.insert(vehicle, VEHICLE_TYPES.get(templateCode));
        return vehicle;
    }

    @Transactional
    public Vehicle patch(UUID vehicleId, String vehicleCode, String licensePlate, Boolean isActive,
                         String templateCode) {
        Vehicle existing = repository.findByIdForUpdate(vehicleId).orElseThrow(VehicleManagementService::notFound);
        Vehicle updated = existing;
        boolean replaceLayout = false;
        if (templateCode != null) {
            VehicleLayoutTemplate template = template(templateCode);
            replaceLayout = !existing.templateCode().equals(templateCode);
            if (replaceLayout) {
                if (existing.hasBeenAssignedToTrip()) {
                    throw new VehicleManagementFailure(VEHICLE_LAYOUT_IMMUTABLE, "templateCode",
                            "Vehicle layout cannot change after Trip assignment.");
                }
                updated = updated.changeTemplate(template);
            }
        }

        String code = vehicleCode == null ? existing.vehicleCode() : requiredText(vehicleCode, "vehicleCode").strip();
        String plate = licensePlate == null ? existing.licensePlate()
                : canonicalPlate(requiredText(licensePlate, "licensePlate"));
        boolean codeChanged = !code.equals(existing.vehicleCode());
        boolean plateChanged = !plate.equals(existing.licensePlate());
        if (codeChanged || plateChanged) {
            ensureAvailable(code, plate, vehicleId, codeChanged, plateChanged);
        }
        if (plateChanged || codeChanged) {
            requireWritten(repository.updateMetadata(vehicleId, code, plate));
            updated = updated.updateMetadata(code, plate);
        }
        if (replaceLayout) {
            requireWritten(repository.replaceLayout(updated, VEHICLE_TYPES.get(templateCode)));
        }
        if (isActive != null && isActive != existing.active()) {
            updated = isActive ? updated.activate() : updated.deactivate();
            requireWritten(repository.updateActivation(vehicleId, isActive));
        }
        return updated;
    }

    @Transactional
    public void delete(UUID vehicleId) {
        Vehicle existing = repository.findByIdForUpdate(vehicleId).orElseThrow(VehicleManagementService::notFound);
        if (existing.hasBeenAssignedToTrip()) {
            throw new VehicleManagementFailure(VEHICLE_REFERENCED, null,
                    "A Vehicle previously assigned to a Trip cannot be deleted.");
        }
        requireWritten(repository.delete(vehicleId));
    }

    private void ensureAvailable(String code, String plate, UUID currentId,
                                 boolean checkCode, boolean checkPlate) {
        // Include legacy rows stored before A01 normalization. Unique constraints
        // remain authoritative for races between normalized A01 writes.
        for (var vehicle : repository.findSummaries()) {
            if (vehicle.vehicleId().equals(currentId)) continue;
            if (checkCode && vehicle.vehicleCode().strip().equals(code)) {
                throw new VehicleManagementFailure(INVALID_REQUEST, "vehicleCode",
                        "A Vehicle with this code already exists.");
            }
            if (checkPlate && canonicalPlate(vehicle.licensePlate()).equals(plate)) {
                throw new VehicleManagementFailure(VEHICLE_LICENSE_PLATE_CONFLICT, "licensePlate",
                        "A Vehicle with this license plate already exists.");
            }
        }
    }

    private static String canonicalPlate(String plate) {
        return plate.trim().toUpperCase(Locale.ROOT);
    }

    private static String requiredText(String value, String field) {
        if (value == null || value.isBlank() || value.indexOf('\0') >= 0) {
            throw new VehicleManagementFailure(INVALID_REQUEST, field, "Provide a nonblank value.");
        }
        return value;
    }

    private static VehicleLayoutTemplate template(String code) {
        return VehicleTemplateCatalog.findByCode(code).orElseThrow(() ->
                new VehicleManagementFailure(INVALID_VEHICLE_TEMPLATE, "templateCode",
                        "Select a supported Vehicle layout template."));
    }

    private static void requireWritten(boolean written) {
        if (!written) {
            throw notFound();
        }
    }

    private static VehicleManagementFailure notFound() {
        return new VehicleManagementFailure(VEHICLE_NOT_FOUND, null, "Vehicle was not found.");
    }

    public record TemplateOption(VehicleLayoutTemplate template, String vehicleType) { }
}
