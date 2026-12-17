package vn.edu.team11.coach.trip.api;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import vn.edu.team11.coach.trip.application.RouteStopManagementService;
import vn.edu.team11.coach.trip.application.RouteStopManagementService.Failure;
import vn.edu.team11.coach.trip.application.RouteStopManagementService.RouteInput;
import vn.edu.team11.coach.trip.application.RouteStopManagementService.RouteView;
import vn.edu.team11.coach.trip.application.RouteStopManagementService.StopInput;
import vn.edu.team11.coach.trip.application.RouteStopManagementService.StopView;

@RestController
public class AdminRouteStopController {
    private final RouteStopManagementService service;

    public AdminRouteStopController(RouteStopManagementService service) { this.service = service; }

    @GetMapping("/api/v1/admin/stops")
    public ResponseEntity<List<StopView>> stops() { return ok(service.stops()); }

    @GetMapping("/api/v1/admin/stops/{id}")
    public ResponseEntity<StopView> stop(@PathVariable UUID id) { return ok(service.stop(id)); }

    @PostMapping("/api/v1/admin/stops")
    public ResponseEntity<StopView> createStop(@RequestBody StopInput input) {
        StopView result = service.createStop(input);
        return ResponseEntity.created(URI.create("/api/v1/admin/stops/" + result.id()))
                .cacheControl(CacheControl.noStore()).body(result);
    }

    @PutMapping("/api/v1/admin/stops/{id}")
    public ResponseEntity<StopView> updateStop(@PathVariable UUID id, @RequestBody StopInput input) {
        return ok(service.updateStop(id, input));
    }

    @DeleteMapping("/api/v1/admin/stops/{id}")
    public ResponseEntity<Void> deleteStop(@PathVariable UUID id) {
        service.deleteStop(id);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @GetMapping("/api/v1/admin/routes")
    public ResponseEntity<List<RouteView>> routes() { return ok(service.routes()); }

    @GetMapping("/api/v1/admin/routes/{id}")
    public ResponseEntity<RouteView> route(@PathVariable UUID id) { return ok(service.route(id)); }

    @PostMapping("/api/v1/admin/routes")
    public ResponseEntity<RouteView> createRoute(@RequestBody RouteInput input) {
        RouteView result = service.createRoute(input);
        return ResponseEntity.created(URI.create("/api/v1/admin/routes/" + result.id()))
                .cacheControl(CacheControl.noStore()).body(result);
    }

    @PutMapping("/api/v1/admin/routes/{id}")
    public ResponseEntity<RouteView> updateRoute(@PathVariable UUID id, @RequestBody RouteInput input) {
        return ok(service.updateRoute(id, input));
    }

    @DeleteMapping("/api/v1/admin/routes/{id}")
    public ResponseEntity<Void> deleteRoute(@PathVariable UUID id) {
        service.deleteRoute(id);
        return ResponseEntity.noContent().cacheControl(CacheControl.noStore()).build();
    }

    @ExceptionHandler(Failure.class)
    ResponseEntity<Map<String, Object>> failure(Failure error) {
        if (error.field() != null) {
            return ResponseEntity.status(error.status()).cacheControl(CacheControl.noStore()).body(
                    Map.of("code", error.code(), "message", error.getMessage(), "fieldErrors",
                            List.of(Map.of("field", error.field(), "message", error.getMessage()))));
        }
        return error(error.status(), error.code(), error.getMessage());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class, MethodArgumentTypeMismatchException.class})
    ResponseEntity<Map<String, Object>> malformed(Exception error) {
        return error(400, "INVALID_REQUEST", "Malformed request.");
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    ResponseEntity<Map<String, Object>> integrity(DataIntegrityViolationException error) {
        String message = error.getMostSpecificCause().getMessage();
        if (message != null && message.contains("route_code_uk")) {
            return error(409, "ROUTE_CODE_CONFLICT", "Route code already exists.");
        }
        if (message != null && message.contains("A02_ROUTE_USED")) {
            return error(409, "ROUTE_ALREADY_ASSIGNED", "Route has been assigned to a Trip.");
        }
        if (message != null && message.contains("A02_STOP_USED")) {
            return error(409, "STOP_ALREADY_USED", "Stop has been used by a Route.");
        }
        if (message != null && message.contains("A02_STOP_INACTIVE")) {
            return error(409, "STOP_INACTIVE", "An inactive Stop cannot be assigned.");
        }
        return error(409, "RECORD_HAS_DEPENDENCIES", "Record has dependent data or conflicts with a constraint.");
    }

    private static <T> ResponseEntity<T> ok(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private static ResponseEntity<Map<String, Object>> error(int status, String code, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(
                Map.of("code", code, "message", message, "fieldErrors", List.of()));
    }
}
