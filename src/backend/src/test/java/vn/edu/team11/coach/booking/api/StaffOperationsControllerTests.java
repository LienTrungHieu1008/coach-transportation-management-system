package vn.edu.team11.coach.booking.api;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import vn.edu.team11.coach.booking.application.StaffLookupService;
import vn.edu.team11.coach.booking.application.StaffTicketFixture;
import vn.edu.team11.coach.booking.application.StaffTicketRecords;
import vn.edu.team11.coach.booking.application.TicketCheckInService;
import vn.edu.team11.coach.booking.domain.TicketStatus;
import vn.edu.team11.coach.identity.infrastructure.SecurityConfiguration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * HTTP + security for UC-S02/S03 with the real services and in-memory fixture Tickets. The Staff
 * principal shape (ROLE_STAFF, name = accountId) is the assumption recorded in the PA5 contract proposal
 * until P02 login is merged.
 */
@WebMvcTest(controllers = {StaffBookingLookupController.class, StaffCheckInController.class})
@Import({SecurityConfiguration.class, StaffOperationsControllerTests.FixtureConfiguration.class})
class StaffOperationsControllerTests {
    private static final String STAFF_ID = "5aaaaaaa-0000-4000-8000-000000000001";
    private static final String TRIP = StaffTicketFixture.TRIP_SCHEDULED.toString();
    private static final String CHECK_INS = "/api/v1/staff/trips/" + TRIP + "/check-ins";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private StaffTicketFixture fixture;

    @BeforeEach
    void resetFixture() {
        fixture.reset();
    }

    @Test
    void anonymousLookupIsUnauthorizedWithoutDisclosure() throws Exception {
        mvc.perform(get("/api/v1/staff/booking-lookup").param("bookingReference", "BK-PA5A01"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"))
                .andExpect(content().string(not(containsString("BK-PA5A01"))));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PASSENGER", "ADMINISTRATOR"})
    void nonStaffRolesAreForbidden(String role) throws Exception {
        mvc.perform(get("/api/v1/staff/booking-lookup").param("bookingReference", "BK-PA5A01")
                        .with(user(STAFF_ID).roles(role)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"))
                .andExpect(content().string(not(containsString("Nguyễn"))));
        mvc.perform(get("/api/v1/staff/trips/" + TRIP + "/tickets/TK-VALID-0001/check-in-eligibility")
                        .with(user(STAFF_ID).roles(role)))
                .andExpect(status().isForbidden());
    }

    @Test
    void staffPrincipalWithoutAccountIdIsForbidden() throws Exception {
        mvc.perform(get("/api/v1/staff/booking-lookup").param("bookingReference", "BK-PA5A01")
                        .with(user("staff").roles("STAFF")))
                .andExpect(status().isForbidden());
    }

    @Test
    void lookupByTelephoneListsSeparateBookingsWithOperationalFieldsOnly() throws Exception {
        mvc.perform(get("/api/v1/staff/booking-lookup").param("contactPhone", "090-123-4567").with(staff()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.truncated").value(false))
                .andExpect(jsonPath("$.items.length()").value(2))
                .andExpect(jsonPath("$.items[0].bookingReference").value("BK-PA5A02"))
                .andExpect(jsonPath("$.items[1].bookingReference").value("BK-PA5A01"))
                .andExpect(jsonPath("$.items[1].paymentStatus").value("Succeeded"))
                .andExpect(jsonPath("$.items[1].boardingStopName").value("Bến xe Phủ Lý"))
                .andExpect(jsonPath("$.items[1].tickets[0].ticketCode").value("TK-VALID-0001"))
                .andExpect(jsonPath("$.items[1].tickets[1].ticketStatus").value("Valid"))
                .andExpect(content().string(not(containsString("email"))))
                .andExpect(content().string(not(containsString("password"))))
                .andExpect(content().string(not(containsString("accountId"))));
        assertThat(fixture.writeAttempts()).isZero();
    }

    @Test
    void lookupCodesAreCaseInsensitiveAndNoMatchIsEmpty() throws Exception {
        mvc.perform(get("/api/v1/staff/booking-lookup").param("ticketCode", "tk-valid-0002").with(staff()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].bookingReference").value("BK-PA5A01"));
        mvc.perform(get("/api/v1/staff/booking-lookup").param("bookingReference", "BK-NOPE").with(staff()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(0));
    }

    @Test
    void lookupRejectsMissingDuplicateOrMultipleKeysAndBadFormats() throws Exception {
        mvc.perform(get("/api/v1/staff/booking-lookup").with(staff()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("lookup"));
        mvc.perform(get("/api/v1/staff/booking-lookup").param("bookingReference", "BK-1")
                        .param("contactPhone", "0901234567").with(staff()))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/v1/staff/booking-lookup").param("ticketCode", "A", "B").with(staff()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("ticketCode"));
        mvc.perform(get("/api/v1/staff/booking-lookup").param("contactPhone", "09012").with(staff()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("contactPhone"));
        mvc.perform(get("/api/v1/staff/booking-lookup").param("bookingReference", "BK 1;drop").with(staff()))
                .andExpect(status().isBadRequest());
    }

    @Test
    void lookupRejectsUnsupportedQueryParameters() throws Exception {
        mvc.perform(get("/api/v1/staff/booking-lookup").param("bookingReference", "BK-PA5A01")
                        .param("page", "2").param("email", "x").with(staff()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.fieldErrors.length()").value(2))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("email"))
                .andExpect(jsonPath("$.fieldErrors[1].field").value("page"))
                .andExpect(content().string(not(containsString("BK-PA5A01"))));
        assertThat(fixture.writeAttempts()).isZero();
    }

    @Test
    void lookupFailureIsServiceUnavailable() throws Exception {
        fixture.failReads();
        mvc.perform(get("/api/v1/staff/booking-lookup").param("bookingReference", "BK-PA5A01").with(staff()))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("LOOKUP_UNAVAILABLE"));
    }

    @Test
    void eligibilityShowsRecordedStopForStaffReviewWithoutWriting() throws Exception {
        mvc.perform(get("/api/v1/staff/trips/" + TRIP + "/tickets/tk-valid-0001/check-in-eligibility").with(staff()))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.eligible").value(true))
                .andExpect(jsonPath("$.ticketCode").value("TK-VALID-0001"))
                .andExpect(jsonPath("$.travellerName").value("Nguyễn Văn An"))
                .andExpect(jsonPath("$.seatCode").value("S07"))
                .andExpect(jsonPath("$.boardingStopId").value(StaffTicketFixture.STOP_1.toString()))
                .andExpect(jsonPath("$.alightingStopName").value("Bến xe Bắc Vinh"))
                .andExpect(jsonPath("$.plannedBoardingTime").value("2026-12-02T01:00:00Z"));
        assertThat(fixture.writeAttempts()).isZero();
    }

    @Test
    void eligibilityFailuresUseExplicitCodes() throws Exception {
        expectEligibility("TK-UNKNOWN-01", 404, "TICKET_NOT_FOUND");
        expectEligibility("TK-OTHER-0001", 422, "WRONG_TRIP");
        expectEligibility("TK-CANCEL-0001", 409, "TICKET_NOT_VALID");
        expectEligibility("TK-PENDING-0001", 409, "BOOKING_NOT_CONFIRMED");
        mvc.perform(get("/api/v1/staff/trips/" + TRIP + "/tickets/TK-CHECKED-0001/check-in-eligibility")
                        .with(staff()))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_CHECKED_IN"))
                .andExpect(jsonPath("$.checkedInAt").value("2026-12-01T22:40:00Z"));
        mvc.perform(get("/api/v1/staff/trips/not-a-uuid/tickets/TK-VALID-0001/check-in-eligibility").with(staff()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("tripId"));
    }

    @Test
    void bookingReferenceListsTicketsButNeverChecksInTheBooking() throws Exception {
        mvc.perform(get("/api/v1/staff/trips/" + TRIP + "/bookings/bk-pa5a01/tickets").with(staff()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tickets.length()").value(2))
                .andExpect(jsonPath("$.tickets[0].ticketStatus").value("Valid"));
        mvc.perform(get("/api/v1/staff/trips/" + StaffTicketFixture.TRIP_OTHER + "/bookings/BK-PA5A01/tickets")
                        .with(staff()))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("WRONG_TRIP"));
        assertThat(fixture.writeAttempts()).isZero();
    }

    @Test
    void checkInRequiresCsrfToken() throws Exception {
        mvc.perform(post(CHECK_INS).with(staff()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("TK-VALID-0001", StaffTicketFixture.STOP_1.toString())))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        assertThat(fixture.writeAttempts()).isZero();
    }

    @Test
    void confirmedCheckInRecordsOnlySelectedTicketWithStaffAndTime() throws Exception {
        mvc.perform(post(CHECK_INS).with(staff()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("tk-valid-0001", StaffTicketFixture.STOP_1.toString())))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", containsString("no-store")))
                .andExpect(jsonPath("$.ticketCode").value("TK-VALID-0001"))
                .andExpect(jsonPath("$.ticketStatus").value("CheckedIn"))
                .andExpect(jsonPath("$.bookingReference").value("BK-PA5A01"))
                .andExpect(jsonPath("$.checkedInAt").value("2026-12-02T00:55:12.123456Z"))
                .andExpect(jsonPath("$.checkedInByStaffId").value(STAFF_ID));
        assertThat(fixture.ticket("TK-VALID-0001").ticketStatus()).isEqualTo(TicketStatus.CheckedIn);
        assertThat(fixture.ticket("TK-VALID-0002").ticketStatus()).isEqualTo(TicketStatus.Valid);

        mvc.perform(post(CHECK_INS).with(staff()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("TK-VALID-0001", StaffTicketFixture.STOP_1.toString())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ALREADY_CHECKED_IN"));
        assertThat(fixture.audits()).hasSize(1);
    }

    @Test
    void checkInRejectsStopMismatchInvalidBodyAndSaveFailure() throws Exception {
        mvc.perform(post(CHECK_INS).with(staff()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("TK-OTHER-0001", StaffTicketFixture.STOP_1.toString())))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("WRONG_TRIP"));
        mvc.perform(post(CHECK_INS).with(staff()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("TK-VALID-0001", StaffTicketFixture.STOP_0.toString())))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("BOARDING_STOP_MISMATCH"));
        mvc.perform(post(CHECK_INS).with(staff()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"ticketCode\":\"\",\"reviewedBoardingStopId\":\"x\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors.length()").value(2));
        mvc.perform(post(CHECK_INS).with(staff()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content("{not json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        fixture.failWrites();
        mvc.perform(post(CHECK_INS).with(staff()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("TK-VALID-0002", StaffTicketFixture.STOP_1.toString())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value("CHECK_IN_UNAVAILABLE"));
        assertThat(fixture.audits()).isEmpty();
    }

    @Test
    void departedTripAllowsIntermediateBoardingOnly() throws Exception {
        var departed = "/api/v1/staff/trips/" + StaffTicketFixture.TRIP_DEPARTED + "/check-ins";
        mvc.perform(post(departed).with(staff()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("TK-DEP-FIRST-01", StaffTicketFixture.STOP_0.toString())))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("FIRST_STOP_AFTER_DEPARTURE"));
        mvc.perform(post(departed).with(staff()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
                        .content(body("TK-DEP-MID-01", StaffTicketFixture.STOP_2.toString())))
                .andExpect(status().isOk());
    }

    private void expectEligibility(String code, int status, String errorCode) throws Exception {
        mvc.perform(get("/api/v1/staff/trips/" + TRIP + "/tickets/" + code + "/check-in-eligibility").with(staff()))
                .andExpect(status().is(status))
                .andExpect(jsonPath("$.code").value(errorCode))
                .andExpect(content().string(not(containsString("travellerName"))));
    }

    private static RequestPostProcessor staff() {
        return user(STAFF_ID).roles("STAFF");
    }

    private static String body(String ticketCode, String stopId) {
        return "{\"ticketCode\":\"" + ticketCode + "\",\"reviewedBoardingStopId\":\"" + stopId + "\"}";
    }

    @TestConfiguration
    static class FixtureConfiguration {
        @Bean
        StaffTicketFixture staffTicketFixture() {
            return new StaffTicketFixture();
        }

        @Bean
        Clock bookingClock() {
            return Clock.fixed(Instant.parse("2026-12-02T00:55:12.123456789Z"), ZoneOffset.UTC);
        }

        @Bean
        StaffLookupService staffLookupService(ObjectProvider<StaffTicketRecords> records) {
            return new StaffLookupService(records);
        }

        @Bean
        TicketCheckInService ticketCheckInService(ObjectProvider<StaffTicketRecords> records, Clock bookingClock) {
            return new TicketCheckInService(records, bookingClock);
        }
    }
}
