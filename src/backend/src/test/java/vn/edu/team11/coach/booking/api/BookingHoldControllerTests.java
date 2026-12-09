package vn.edu.team11.coach.booking.api;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import vn.edu.team11.coach.booking.application.BookingHoldService;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.domain.BookingStatus;
import vn.edu.team11.coach.identity.infrastructure.SecurityConfiguration;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(BookingHoldController.class)
@Import(SecurityConfiguration.class)
class BookingHoldControllerTests {
    private static final String ACCOUNT = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1";
    private static final String KEY = "eeeeeeee-eeee-4eee-8eee-eeeeeeeeeeee";
    private static final String BODY = """
            {"tripId":"11111111-1111-4111-8111-111111111111",
             "fromStopId":"22222222-2222-4222-8222-222222222222",
             "toStopId":"33333333-3333-4333-8333-333333333333",
             "seats":[{"physicalSeatId":"77777777-7777-4777-8777-777777777777","travellerName":"Huy"}],
             "expectedTotalAmountVnd":250000}
            """;
    @Autowired MockMvc mvc;
    @MockitoBean BookingHoldService service;

    @Test
    void anonymousWritesAndWrongRolesStayProtectedByAuthenticationAndCsrf() throws Exception {
        mvc.perform(post("/api/v1/bookings").contentType("application/json").content(BODY))
                .andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/bookings").with(csrf()).contentType("application/json").content(BODY))
                .andExpect(status().isUnauthorized());
        for (String role : List.of("STAFF", "ADMINISTRATOR")) {
            mvc.perform(post("/api/v1/bookings").with(user(ACCOUNT).roles(role)).with(csrf())
                    .contentType("application/json").content(BODY)).andExpect(status().isForbidden());
        }
        verifyNoInteractions(service);
    }

    @Test
    void rejectsMissingRepeatedAndMalformedKeyAndNonIntegerPrice() throws Exception {
        for (String body : List.of(BODY.replace("250000", "250000.0"), BODY.replace("250000", "\"250000\""),
                BODY.replace("250000", "null"), BODY.replace("250000", "-1"), BODY + " {}",
                BODY.replace("\"tripId\":", "\"tripId\":null,\"tripId\":"))) {
            mvc.perform(post("/api/v1/bookings").with(user(ACCOUNT).roles("PASSENGER")).with(csrf())
                    .header("Idempotency-Key", KEY).contentType("application/json").content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        for (String[] keys : List.of(new String[]{}, new String[]{"bad"}, new String[]{KEY, KEY})) {
            var request = post("/api/v1/bookings").with(user(ACCOUNT).roles("PASSENGER")).with(csrf())
                    .contentType("application/json").content(BODY);
            if (keys.length > 0) request.header("Idempotency-Key", (Object[]) keys);
            mvc.perform(request).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(service);
    }

    @Test
    void createAndReplayKeepWireShapeAndUseServerAuthenticatedAccount() throws Exception {
        var now = Instant.parse("2026-12-01T00:00:00Z");
        var response = new BookingHoldService.Confirmation(UUID.fromString(KEY), "BK-EXAMPLE", BookingStatus.Pending,
                250000, now, now.plusSeconds(600));
        when(service.create(eq(UUID.fromString(ACCOUNT)), any(), eq(250000L), eq(UUID.fromString(KEY))))
                .thenReturn(new BookingHoldService.Creation(response, true), new BookingHoldService.Creation(response, false));
        for (int attempt = 0; attempt < 2; attempt++) {
            mvc.perform(post("/api/v1/bookings").with(user(ACCOUNT).roles("PASSENGER")).with(csrf())
                    .header("Idempotency-Key", KEY).contentType("application/json").content(BODY))
                    .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.bookingId").value(KEY))
                    .andExpect(jsonPath("$.bookingReference").value("BK-EXAMPLE"))
                    .andExpect(jsonPath("$.totalAmountVnd").value(250000))
                    .andExpect(jsonPath("$.status").value("Pending"))
                    .andExpect(jsonPath("$.expiresAt").value("2026-12-01T00:10:00Z"))
                    .andExpect(jsonPath("$.payloadHash").doesNotExist());
        }
    }

    @Test
    void dependencyFailureAndBusinessConflictUseBookingErrorEnvelope() throws Exception {
        when(service.create(any(), any(), anyLong(), any())).thenThrow(new BookingProblem("BOOKING_UNAVAILABLE"),
                new BookingProblem("SEAT_CONFLICT"));
        for (int code : List.of(503, 409)) {
            mvc.perform(post("/api/v1/bookings").with(user(ACCOUNT).roles("PASSENGER")).with(csrf())
                    .header("Idempotency-Key", KEY).contentType("application/json").content(BODY))
                    .andExpect(status().is(code)).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.fieldErrors").isArray());
        }
    }
}
