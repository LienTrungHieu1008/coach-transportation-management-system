package vn.edu.team11.coach.trip.api;

import static vn.edu.team11.coach.trip.application.A03Models.*;

import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import vn.edu.team11.coach.trip.application.A03ManagementService;

@RestController
@RequestMapping("/api/v1/admin")
public class AdminScheduleTripController {
    private final A03ManagementService service;

    public AdminScheduleTripController(A03ManagementService service) { this.service = service; }

    @GetMapping("/schedules")
    public List<ScheduleView> schedules(Authentication auth) { admin(auth); return service.schedules(); }

    @GetMapping("/schedules/{id}")
    public ScheduleView schedule(Authentication auth, @PathVariable UUID id) { admin(auth); return service.schedule(id); }

    @PostMapping("/schedules")
    public ResponseEntity<ScheduleView> createSchedule(Authentication auth, @RequestBody ScheduleInput input) {
        admin(auth);
        ScheduleView result = service.createSchedule(input);
        return ResponseEntity.created(URI.create("/api/v1/admin/schedules/" + result.scheduleId())).body(result);
    }

    @PutMapping("/schedules/{id}")
    public ScheduleView updateSchedule(Authentication auth, @PathVariable UUID id, @RequestBody ScheduleInput input) {
        admin(auth);
        return service.updateSchedule(id, input);
    }

    @PatchMapping("/schedules/{id}/retire")
    public ScheduleView retireSchedule(Authentication auth, @PathVariable UUID id) {
        admin(auth);
        return service.retireSchedule(id);
    }

    @PostMapping("/trip-generations/preview")
    public GenerationPreview preview(Authentication auth, @RequestBody GenerationInput input) {
        admin(auth);
        return service.preview(input);
    }

    @PostMapping("/trip-generations")
    public ResponseEntity<List<TripView>> confirm(Authentication auth, @RequestBody GenerationInput input) {
        admin(auth);
        return ResponseEntity.status(201).body(service.confirm(input));
    }

    @GetMapping("/trips")
    public List<TripView> trips(Authentication auth) { admin(auth); return service.trips(); }

    @GetMapping("/trips/{id}")
    public TripView trip(Authentication auth, @PathVariable UUID id) { admin(auth); return service.trip(id); }

    @PutMapping("/trips/{id}")
    public TripView updateTrip(Authentication auth, @PathVariable UUID id, @RequestBody TripUpdate input) {
        admin(auth);
        return service.updateTrip(id, input);
    }

    @DeleteMapping("/trips/{id}")
    public ResponseEntity<Void> deleteTrip(Authentication auth, @PathVariable UUID id) {
        admin(auth);
        service.deleteTrip(id);
        return ResponseEntity.noContent().build();
    }

    private static void admin(Authentication auth) {
        if (auth == null || auth.getAuthorities().stream()
                .noneMatch(authority -> "ROLE_ADMINISTRATOR".equals(authority.getAuthority()))) {
            throw new AccessDeniedException("Administrator authority is required.");
        }
    }
}
