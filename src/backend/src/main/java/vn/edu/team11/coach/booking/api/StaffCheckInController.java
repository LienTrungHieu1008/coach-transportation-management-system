package vn.edu.team11.coach.booking.api;

import java.util.ArrayList;
import java.util.UUID;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import vn.edu.team11.coach.booking.application.TicketCheckInService;

/** UC-S03 Check In Passenger, including UC-C01 before review and again before saving. */
@RestController
public class StaffCheckInController {
    private final TicketCheckInService service;

    public StaffCheckInController(TicketCheckInService service) {
        this.service = service;
    }

    @GetMapping("/api/v1/staff/trips/{tripId}/tickets/{ticketCode}/check-in-eligibility")
    public ResponseEntity<StaffOperationsResponses.EligibilityResponse> eligibility(
            @PathVariable String tripId, @PathVariable String ticketCode, Authentication authentication) {
        StaffRequests.requireStaff(authentication);
        var trip = StaffRequests.uuid(tripId, "tripId");
        var code = StaffRequests.code(ticketCode, "ticketCode");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(StaffOperationsResponses.EligibilityResponse.of(service.validate(trip, code)));
    }

    @GetMapping("/api/v1/staff/trips/{tripId}/bookings/{bookingReference}/tickets")
    public ResponseEntity<StaffOperationsResponses.BookingTicketsResponse> bookingTickets(
            @PathVariable String tripId, @PathVariable String bookingReference, Authentication authentication) {
        StaffRequests.requireStaff(authentication);
        var trip = StaffRequests.uuid(tripId, "tripId");
        var reference = StaffRequests.code(bookingReference, "bookingReference");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(StaffOperationsResponses.BookingTicketsResponse.of(service.ticketsOfBooking(trip, reference)));
    }

    @PostMapping("/api/v1/staff/trips/{tripId}/check-ins")
    public ResponseEntity<StaffOperationsResponses.CheckInResponse> checkIn(
            @PathVariable String tripId, @RequestBody StaffOperationsResponses.CheckInRequest body,
            Authentication authentication) {
        UUID staff = StaffRequests.requireStaff(authentication);
        var trip = StaffRequests.uuid(tripId, "tripId");
        var fields = new ArrayList<StaffRequests.InvalidStaffRequestException.Field>();
        String code = null;
        UUID reviewedStop = null;
        try {
            code = StaffRequests.code(body == null ? null : body.ticketCode(), "ticketCode");
        } catch (StaffRequests.InvalidStaffRequestException failure) {
            fields.addAll(failure.fields());
        }
        try {
            reviewedStop = StaffRequests.uuid(body == null ? null : body.reviewedBoardingStopId(),
                    "reviewedBoardingStopId");
        } catch (StaffRequests.InvalidStaffRequestException failure) {
            fields.addAll(failure.fields());
        }
        if (!fields.isEmpty()) {
            throw new StaffRequests.InvalidStaffRequestException(fields);
        }
        var result = service.checkIn(trip, code, reviewedStop, staff);
        return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore())
                .body(StaffOperationsResponses.CheckInResponse.of(result));
    }
}
