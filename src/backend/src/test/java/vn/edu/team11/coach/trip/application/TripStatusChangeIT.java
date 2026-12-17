package vn.edu.team11.coach.trip.application;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.TestInstance;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import static org.mockito.Mockito.when;
import static vn.edu.team11.coach.trip.TripSearchTestData.DAY;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static vn.edu.team11.coach.trip.contract.TripStatus.Departed;
import static vn.edu.team11.coach.trip.contract.TripStatus.Scheduled;

@SpringBootTest(properties = {
        "spring.flyway.schemas=s04_status_test",
        "spring.flyway.default-schema=s04_status_test",
        "spring.datasource.hikari.schema=s04_status_test",
        "booking.expiry.cleanup.enabled=false"
})
@DirtiesContext
@AutoConfigureMockMvc
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@Sql("/fixtures/trip_demo.sql")
class TripStatusChangeIT {
    private static final UUID TRIP = DAY;
    private static final UUID STAFF = UUID.fromString("13000000-0000-4000-8000-000000000002");
    private static final Instant NOW = Instant.parse("2026-11-20T02:00:00Z");

    @Autowired JdbcTemplate jdbc;
    @Autowired TripStatusChangeService service;
    @Autowired MockMvc mvc;

    @MockitoBean(name = "tripSearchClock") Clock clock;

    @BeforeEach
    void seed() {
        when(clock.instant()).thenReturn(NOW);
    }

    @AfterAll
    void clean() {
        jdbc.execute("DROP SCHEMA s04_status_test CASCADE");
    }

    private void validDepartureCommitsStatusAndHistory() throws Exception {
        jdbc.update("""
                INSERT INTO identity_account(account_id, email, password_hash, full_name, phone, role, status)
                VALUES (?, 's04@example.invalid', 'TEST_ONLY', 'S04 Staff', '0900000000', 'STAFF', 'ACTIVE')
                """, STAFF);
        var path = "/api/v1/staff/trips/" + TRIP + "/status";
        var body = """
                {"reviewedStatus":"Scheduled","nextStatus":"Departed",
                 "staffId":"13000000-0000-4000-8000-000000000099"}
                """;
        mvc.perform(patch(path).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(patch(path).with(user(STAFF.toString()).roles("PASSENGER")).with(csrf())
                        .contentType("application/json").content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
        var staff = user(STAFF.toString()).roles("STAFF");
        mvc.perform(patch(path).with(staff).contentType("application/json").content(body))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
        assertThat(storedStatus()).isEqualTo("Scheduled");
        mvc.perform(patch(path).with(staff).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.status").value("Departed"));
        mvc.perform(patch(path).with(staff).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STATUS_CHANGED"));
        assertThat(storedStatus()).isEqualTo("Departed");
        assertThat(jdbc.queryForMap("SELECT * FROM trip_status_history"))
                .containsEntry("staff_id", STAFF).containsEntry("trip_id", TRIP)
                .containsEntry("previous_status", "Scheduled").containsEntry("next_status", "Departed");
    }

    @Test
    void failedHistoryInsertRollsBackStatusUpdate() throws Exception {
        assertThatThrownBy(() -> service.advance(TRIP, UUID.randomUUID(), Scheduled, Departed, null, null))
                .isInstanceOf(DataIntegrityViolationException.class);
        assertThat(storedStatus()).isEqualTo("Scheduled");
        assertThat(jdbc.queryForList("SELECT * FROM trip_status_history")).isEmpty();
        validDepartureCommitsStatusAndHistory();
    }

    private String storedStatus() {
        return jdbc.queryForObject("SELECT status FROM trip WHERE trip_id = ?", String.class, TRIP);
    }

}
