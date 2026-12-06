package vn.edu.team11.coach.trip.api;

import java.io.IOException;
import java.net.URI;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.ObjectReader;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import vn.edu.team11.coach.trip.application.VehicleManagementFailure;
import vn.edu.team11.coach.trip.application.VehicleManagementService;
import vn.edu.team11.coach.trip.domain.Vehicle;

import static vn.edu.team11.coach.trip.application.VehicleManagementFailure.Code.INVALID_REQUEST;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminVehicleController {
    private static final Set<String> CREATE_FIELDS = Set.of("vehicleCode", "licensePlate", "templateCode");
    private static final Set<String> PATCH_FIELDS = Set.of("vehicleCode", "licensePlate", "templateCode", "isActive");

    private final VehicleManagementService service;
    private final ObjectReader requestReader;

    public AdminVehicleController(VehicleManagementService service, ObjectMapper json) {
        this.service = service;
        requestReader = json.readerFor(JsonNode.class).with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @GetMapping("/vehicle-layout-templates")
    public List<TemplateResponse> templates(Authentication auth) {
        requireAdmin(auth);
        return service.templates().stream().map(option -> {
            var template = option.template();
            return new TemplateResponse(template.templateCode(), option.vehicleType() + " " + template.capacity()
                    + " chỗ", template.capacity(), template.seatPositions().stream()
                    .map(seat -> new TemplateSeat(seat.seatCode(), seat.deck(), seat.row(), seat.column())).toList());
        }).toList();
    }

    @GetMapping("/vehicles")
    public List<Summary> list(Authentication auth) {
        requireAdmin(auth);
        return service.list().stream().map(vehicle -> new Summary(vehicle.vehicleId(), vehicle.vehicleCode(),
                vehicle.licensePlate(), vehicle.templateCode(), vehicle.capacity(), vehicle.active(),
                vehicle.hasBeenAssignedToTrip())).toList();
    }

    @GetMapping("/vehicles/{vehicleId}")
    public Detail detail(Authentication auth, @PathVariable String vehicleId) {
        requireAdmin(auth);
        return toDetail(service.detail(parseId(vehicleId)));
    }

    @PostMapping("/vehicles")
    public ResponseEntity<Detail> create(Authentication auth, HttpServletRequest request) {
        requireAdmin(auth);
        JsonNode body = readBody(request, CREATE_FIELDS);
        Vehicle created = service.create(text(body, "vehicleCode", true), text(body, "licensePlate", true),
                text(body, "templateCode", true));
        return ResponseEntity.created(URI.create("/api/v1/admin/vehicles/" + created.vehicleId()))
                .body(toDetail(created));
    }

    @PatchMapping("/vehicles/{vehicleId}")
    public Detail patch(Authentication auth, @PathVariable String vehicleId, HttpServletRequest request) {
        requireAdmin(auth);
        JsonNode body = readBody(request, PATCH_FIELDS);
        JsonNode activation = body.get("isActive");
        if (activation != null && !activation.isBoolean()) {
            throw invalid("isActive", "Provide a boolean.");
        }
        return toDetail(service.patch(parseId(vehicleId), text(body, "vehicleCode", false),
                text(body, "licensePlate", false), activation == null ? null : activation.booleanValue(),
                text(body, "templateCode", false)));
    }

    @DeleteMapping("/vehicles/{vehicleId}")
    public ResponseEntity<Void> delete(Authentication auth, @PathVariable String vehicleId) {
        requireAdmin(auth);
        service.delete(parseId(vehicleId));
        return ResponseEntity.noContent().build();
    }

    private JsonNode readBody(HttpServletRequest request, Set<String> allowedFields) {
        JsonNode body;
        try {
            String contentType = request.getContentType();
            if (contentType == null || !MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(contentType))) {
                throw invalid(null, "Send an application/json request body.");
            }
            body = requestReader.readValue(request.getInputStream());
        } catch (IOException | IllegalArgumentException ex) {
            throw invalid(null, "Send a valid JSON object.");
        }
        if (body == null || !body.isObject() || body.isEmpty()) {
            throw invalid(null, "Send a nonempty JSON object.");
        }
        var fields = body.fieldNames();
        while (fields.hasNext()) {
            String field = fields.next();
            if (!allowedFields.contains(field)) {
                throw invalid(field, "This field is not accepted.");
            }
        }
        return body;
    }

    private static String text(JsonNode body, String field, boolean required) {
        JsonNode value = body.get(field);
        if (value == null && !required) {
            return null;
        }
        if (value == null || !value.isTextual()) {
            throw invalid(field, "Provide a string.");
        }
        return value.textValue();
    }

    private static UUID parseId(String value) {
        try {
            UUID id = UUID.fromString(value);
            if (id.toString().equalsIgnoreCase(value)) {
                return id;
            }
        } catch (IllegalArgumentException ignored) {
            // Return the same validation error for invalid and noncanonical UUIDs.
        }
        throw invalid("vehicleId", "Provide a UUID.");
    }

    private static void requireAdmin(Authentication auth) {
        if (auth == null || auth.getAuthorities().stream()
                .noneMatch(authority -> "ROLE_ADMINISTRATOR".equals(authority.getAuthority()))) {
            throw new AccessDeniedException("Administrator authority is required.");
        }
    }

    private static VehicleManagementFailure invalid(String field, String message) {
        return new VehicleManagementFailure(INVALID_REQUEST, field, message);
    }

    private static Detail toDetail(Vehicle vehicle) {
        return new Detail(vehicle.vehicleId(), vehicle.vehicleCode(), vehicle.licensePlate(), vehicle.templateCode(),
                vehicle.capacity(), vehicle.active(), vehicle.hasBeenAssignedToTrip(), vehicle.seatLayoutId(),
                vehicle.physicalSeats().stream().map(seat -> new PhysicalSeatResponse(seat.physicalSeatId(),
                        seat.seatCode(), seat.deck(), seat.row(), seat.column())).toList());
    }

    public record Summary(UUID vehicleId, String vehicleCode, String licensePlate, String templateCode, int capacity,
                          boolean isActive, boolean everAssignedToTrip) { }

    public record Detail(UUID vehicleId, String vehicleCode, String licensePlate, String templateCode, int capacity,
                         boolean isActive, boolean everAssignedToTrip, UUID seatLayoutId,
                         List<PhysicalSeatResponse> seats) { }

    public record PhysicalSeatResponse(UUID physicalSeatId, String label, int deck, int row, int column) { }

    public record TemplateResponse(String templateCode, String displayName, int capacity, List<TemplateSeat> seats) { }

    public record TemplateSeat(String label, int deck, int row, int column) { }
}
