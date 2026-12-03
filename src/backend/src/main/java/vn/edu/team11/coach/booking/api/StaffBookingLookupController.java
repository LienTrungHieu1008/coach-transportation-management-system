package vn.edu.team11.coach.booking.api;

import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import vn.edu.team11.coach.booking.application.StaffLookupService;

/** UC-S02 Look Up Booking for Staff. */
@RestController
public class StaffBookingLookupController {
    private final StaffLookupService service;

    public StaffBookingLookupController(StaffLookupService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/staff/booking-lookup")
    public ResponseEntity<StaffOperationsResponses.LookupResponse> lookup(
            @RequestParam MultiValueMap<String, String> query, Authentication authentication) {
        StaffRequests.requireStaff(authentication);
        var key = StaffRequests.lookupKey(query);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(StaffOperationsResponses.LookupResponse.of(service.lookup(key)));
    }
}
