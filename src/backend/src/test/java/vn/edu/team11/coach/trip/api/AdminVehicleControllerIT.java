package vn.edu.team11.coach.trip.api;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import javax.sql.DataSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties = {
        "spring.flyway.schemas=a01_admin_test",
        "spring.flyway.default-schema=a01_admin_test",
        "spring.datasource.hikari.schema=a01_admin_test",
        // Isolate deactivation from normal expiry while comparing the fixture rows.
        "booking.expiry.cleanup.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AdminVehicleControllerIT {
    private static final String VEHICLES = "/api/v1/admin/vehicles";
    private static final String TEMPLATES = "/api/v1/admin/vehicle-layout-templates";
    private static final String TRIP = "11111111-1111-4111-8111-111111111111";
    private static final String FROM = "22222222-2222-4222-8222-222222222222";
    private static final String TO = "99999999-9999-4999-8999-999999999999";
    private static final String BODY =
            """
            {"vehicleCode":"BUS","licensePlate":" 29a-123.45 ","templateCode":"SEATED_29"}
            """;

    @Autowired private WebApplicationContext context;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private ObjectMapper json;
    @MockitoBean(name = "bookingClock") private Clock clock;
    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterAll
    void dropSchema() {
        jdbc.execute("DROP SCHEMA a01_admin_test CASCADE");
    }

    @Test
    void anonymousIsRejectedByExistingChain() throws Exception {
        mvc.perform(get(VEHICLES)).andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
        mvc.perform(post(VEHICLES).with(csrf()).contentType("application/json").content(BODY))
                .andExpect(status().isUnauthorized());
        mvc.perform(post(VEHICLES).contentType("application/json").content(BODY))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"PASSENGER", "STAFF"})
    void nonAdminIsRejectedBeforeRequestValidation(String role) throws Exception {
        mvc.perform(get(TEMPLATES).with(user("user").roles(role))).andExpect(status().isForbidden());
        mvc.perform(patch(VEHICLES + "/invalid").with(user("user").roles(role)).with(csrf())
                .contentType("application/json").content("malformed"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void allAdminWritesRequireCsrf() throws Exception {
        mvc.perform(post(VEHICLES).with(admin()).contentType("application/json").content(BODY))
                .andExpect(status().isForbidden());
        mvc.perform(patch(VEHICLES + "/" + UUID.randomUUID()).with(admin()).with(csrf().useInvalidToken())
                .contentType("application/json").content("{}")).andExpect(status().isForbidden());
        mvc.perform(delete(VEHICLES + "/" + UUID.randomUUID()).with(admin())).andExpect(status().isForbidden());
    }

    @Test
    void catalogListsAllFourTemplatesAndTheirPositions() throws Exception {
        mvc.perform(get(TEMPLATES).with(admin())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.length()").value(4))
                .andExpect(jsonPath("$[0].templateCode").value("SEATED_29"))
                .andExpect(jsonPath("$[0].seats.length()").value(29))
                .andExpect(jsonPath("$[1].capacity").value(45))
                .andExpect(jsonPath("$[2].capacity").value(16))
                .andExpect(jsonPath("$[3].capacity").value(34))
                .andExpect(jsonPath("$[0].seats[0].physicalSeatId").doesNotExist());
    }

    @Test
    void createsListsReplacesDeactivatesAndDeletesUnusedVehicle() throws Exception {
        JsonNode original = create("CRUD", " 29a-100.01 ", "SEATED_29");
        String id = original.path("vehicleId").asText();
        String uri = VEHICLES + "/" + id;
        assertThat(original.path("licensePlate").asText()).isEqualTo("29A-100.01");
        assertThat(original.path("seats")).hasSize(29);
        mvc.perform(get(VEHICLES).with(admin())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$[?(@.vehicleId == '" + id + "')].seats").isEmpty());
        mvc.perform(get(uri).with(admin())).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.seats[0].label").value("S01"));
        var updated = read(mvc.perform(patch(uri).with(admin()).with(csrf()).contentType("application/json")
                        .content("""
                                {"templateCode":"SLEEPER_34","vehicleCode":"CRUD-NEW","isActive":false}
                                """))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andExpect(jsonPath("$.capacity").value(34))
                .andExpect(jsonPath("$.isActive").value(false)).andReturn().getResponse().getContentAsString());
        assertThat(updated.path("seatLayoutId")).isNotEqualTo(original.path("seatLayoutId"));
        assertThat(updated.path("seats")).hasSize(34);
        assertThat(jdbc.queryForObject("SELECT vehicle_type FROM vehicle WHERE vehicle_id = ?", String.class,
                UUID.fromString(id))).isEqualTo("Giường nằm");
        mvc.perform(delete(uri).with(admin()).with(csrf())).andExpect(status().isNoContent())
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
        mvc.perform(get(uri).with(admin())).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("VEHICLE_NOT_FOUND"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            {"vehicleCode":"X","licensePlate":"P","templateCode":"LIMO_16","capacity":16}|400|INVALID_REQUEST
            {"vehicleCode":"X","licensePlate":"P","templateCode":"UNKNOWN"}|422|INVALID_VEHICLE_TEMPLATE
            {"vehicleCode":"X","licensePlate":" ","templateCode":"LIMO_16"}|400|INVALID_REQUEST
            {"vehicleCode":"X","licensePlate":42,"templateCode":"LIMO_16"}|400|INVALID_REQUEST
            {"vehicleCode":"X","licensePlate":"P","templateCode":"LIMO_16"} {}|400|INVALID_REQUEST
            """)
    void rejectsInvalidCreate(String body, int statusCode, String code) throws Exception {
        mvc.perform(post(VEHICLES).with(admin()).with(csrf()).contentType("application/json").content(body))
                .andExpect(status().is(statusCode)).andExpect(jsonPath("$.code").value(code))
                .andExpect(jsonPath("$.fieldErrors").isArray());
    }

    @Test
    void rejectsInvalidPatchAndCanonicalPlateDuplicates() throws Exception {
        create("DUP-A", " 51b-202.22 ", "LIMO_16");
        String id = create("DUP-B", "51B-202.23", "SEATED_45").path("vehicleId").asText();
        String uri = VEHICLES + "/" + id;
        mvc.perform(post(VEHICLES).with(admin()).with(csrf()).contentType("application/json")
                        .content("""
                                {"vehicleCode":"DUP-C","licensePlate":"51B-202.22","templateCode":"LIMO_16"}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VEHICLE_LICENSE_PLATE_CONFLICT"));
        mvc.perform(post(VEHICLES).with(admin()).with(csrf()).contentType("application/json")
                        .content("""
                                {"vehicleCode":"DUP-A","licensePlate":"51B-202.24","templateCode":"LIMO_16"}
                                """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.fieldErrors[0].field").value("vehicleCode"));
        mvc.perform(patch(uri).with(admin()).with(csrf()).contentType("application/json")
                        .content("""
                                {"licensePlate":" 51b-202.22 "}
                                """))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("VEHICLE_LICENSE_PLATE_CONFLICT"));
        for (String invalid : new String[]{"{}", "{\"isActive\":null}", "{\"isActive\":\"false\"}",
                "{\"physicalSeatId\":\"x\"}", "{\"seats\":[]}"}) {
            mvc.perform(patch(uri).with(admin()).with(csrf()).contentType("application/json").content(invalid))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
    }

    @Test
    void normalizesVehicleCodeBeforePersistenceAndDuplicateChecks() throws Exception {
        JsonNode original = create("  Bus-1.  ", "CODE-01", "SEATED_29");
        String id = original.path("vehicleId").asText();
        assertThat(original.path("vehicleCode").asText()).isEqualTo("Bus-1.");
        assertThat(jdbc.queryForObject("SELECT vehicle_code FROM vehicle WHERE vehicle_id = ?", String.class,
                UUID.fromString(id))).isEqualTo("Bus-1.");
        mvc.perform(post(VEHICLES).with(admin()).with(csrf()).contentType("application/json")
                        .content("{\"vehicleCode\":\" Bus-1. \",\"licensePlate\":\"CODE-02\",\"templateCode\":\"LIMO_16\"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("vehicleCode"));
        JsonNode other = create("Bus-2", "CODE-03", "LIMO_16");
        String otherUri = VEHICLES + "/" + other.path("vehicleId").asText();
        mvc.perform(patch(otherUri).with(admin()).with(csrf()).contentType("application/json")
                        .content("{\"vehicleCode\":\" Bus-1. \"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                .andExpect(jsonPath("$.fieldErrors[0].field").value("vehicleCode"));
        mvc.perform(patch(otherUri).with(admin()).with(csrf()).contentType("application/json")
                        .content("{\"vehicleCode\":\"  Bus-2.  \"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.vehicleCode").value("Bus-2."));
    }

    @Test
    void rejectsMalformedBodiesAndBlankNormalizedCodes() throws Exception {
        String id = create("INPUT", "INPUT-01", "SEATED_29").path("vehicleId").asText();
        for (String body : new String[]{
                "{\"vehicleCode\":\"A\",\"vehicleCode\":\"B\",\"licensePlate\":\"P\",\"templateCode\":\"LIMO_16\"}",
                "{\"vehicleCode\":", "{\"vehicleCode\":\"A\",\"licensePlate\":\"P\",\"templateCode\":\"LIMO_16\"} true",
                "{\"vehicleCode\":\"  \" ,\"licensePlate\":\"P\",\"templateCode\":\"LIMO_16\"}"}) {
            mvc.perform(post(VEHICLES).with(admin()).with(csrf()).contentType("application/json").content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
        mvc.perform(patch(VEHICLES + "/" + id).with(admin()).with(csrf()).contentType("application/json")
                        .content("{\"vehicleCode\":\"  \"}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.fieldErrors[0].field").value("vehicleCode"));
        mvc.perform(post(VEHICLES).with(admin()).with(csrf()).contentType("text/plain").content(BODY))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        mvc.perform(patch(VEHICLES + "/" + id).with(admin()).with(csrf()).contentType("text/plain")
                        .content("{\"isActive\":false}"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void rejectsMalformedAndNoncanonicalVehicleIds() throws Exception {
        for (String id : new String[]{"invalid", "1-1-1-1-1", "66666666-6666-4666-8666-66666666666"}) {
            mvc.perform(get(VEHICLES + "/" + id).with(admin()))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"))
                    .andExpect(jsonPath("$.fieldErrors[0].field").value("vehicleId"));
            mvc.perform(delete(VEHICLES + "/" + id).with(admin()).with(csrf()))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
        }
    }

    @Test
    void assignedLayoutsRemainStableAndP07UsesTwoDifferentCapacities() throws Exception {
        when(clock.instant()).thenReturn(Instant.parse("2026-11-19T00:08:00Z"));
        new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                new ClassPathResource("fixtures/trip_demo.sql"),
                new ClassPathResource("fixtures/booking_availability.sql")).execute(dataSource);
        for (String template : new String[]{"LIMO_16", "SLEEPER_34"}) {
            JsonNode vehicle = create(template, "P07-" + template, template);
            UUID id = UUID.fromString(vehicle.path("vehicleId").asText());
            UUID trip = UUID.randomUUID();
            assignLikeDemo(trip, id);
            jdbc.update("""
                    INSERT INTO trip_stop (trip_id, route_id, stop_id, planned_arrival_time, planned_departure_time)
                    SELECT ?, route_id, stop_id, planned_arrival_time, planned_departure_time
                    FROM trip_stop WHERE trip_id = ?::uuid
                    """, trip, TRIP);
            jdbc.update("""
                    INSERT INTO leg_fare (trip_id, from_stop_id, to_stop_id, fare_amount_vnd)
                    SELECT ?, from_stop_id, to_stop_id, fare_amount_vnd FROM leg_fare WHERE trip_id = ?::uuid
                    """, trip, TRIP);
            String availability = "/api/v1/trips/" + trip + "/seat-availability";
            JsonNode published = read(mvc.perform(get(availability).param("fromStopId", FROM).param("toStopId", TO))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
            assertThat(published.path("seats")).hasSize(vehicle.path("capacity").asInt());
            assertThat(published.path("seats")).extracting(seat -> seat.path("physicalSeatId"))
                    .containsExactlyElementsOf(java.util.stream.StreamSupport.stream(
                            vehicle.path("seats").spliterator(), false).map(seat -> seat.path("physicalSeatId")).toList());

            String uri = VEHICLES + "/" + id;
            mvc.perform(patch(uri).with(admin()).with(csrf()).contentType("application/json")
                            .content("""
                                    {"templateCode":"SEATED_29"}
                                    """))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VEHICLE_LAYOUT_IMMUTABLE"));
            JsonNode inactive = read(mvc.perform(patch(uri).with(admin()).with(csrf()).contentType("application/json")
                            .content("""
                                    {"isActive":false,"vehicleCode":"RETIRED-%s"}
                                    """.formatted(template)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.everAssignedToTrip").value(true))
                    .andExpect(jsonPath("$.isActive").value(false)).andReturn().getResponse().getContentAsString());
            assertThat(inactive.path("seats")).isEqualTo(vehicle.path("seats"));
            assertThat(inactive.path("seatLayoutId")).isEqualTo(vehicle.path("seatLayoutId"));
            mvc.perform(get(availability).param("fromStopId", FROM).param("toStopId", TO))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("ESSENTIAL_DATA_INCOMPLETE"));
            mvc.perform(delete(uri).with(admin()).with(csrf()))
                    .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("VEHICLE_REFERENCED"));
            assertThatThrownBy(() -> assignLikeDemo(UUID.randomUUID(), id))
                    .isInstanceOf(DataIntegrityViolationException.class);
        }
        var bookings = jdbc.queryForList("SELECT * FROM booking ORDER BY booking_id");
        var holds = jdbc.queryForList("SELECT * FROM seat_allocation ORDER BY seat_allocation_id");
        var trips = jdbc.queryForList("SELECT * FROM trip ORDER BY trip_id");
        assertThat(bookings).isNotEmpty();
        assertThat(holds).isNotEmpty();
        mvc.perform(patch(VEHICLES + "/66666666-6666-4666-8666-666666666666")
                        .with(admin()).with(csrf()).contentType("application/json").content("{\"isActive\":false}"))
                .andExpect(status().isOk());
        assertThat(jdbc.queryForList("SELECT * FROM booking ORDER BY booking_id")).isEqualTo(bookings);
        assertThat(jdbc.queryForList("SELECT * FROM seat_allocation ORDER BY seat_allocation_id")).isEqualTo(holds);
        assertThat(jdbc.queryForList("SELECT * FROM trip ORDER BY trip_id")).isEqualTo(trips);
    }

    private void assignLikeDemo(UUID trip, UUID vehicle) {
        UUID scheduleId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO schedule (schedule_id, route_id, operating_days, first_stop_departure_time)
                SELECT ?, route_id, operating_days, first_stop_departure_time
                FROM schedule WHERE schedule_id = (SELECT schedule_id FROM trip WHERE trip_id = ?::uuid)
                """, scheduleId, TRIP);
        jdbc.update("""
                INSERT INTO trip (trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                SELECT ?, route_id, ?, ?, departure_date, status FROM trip WHERE trip_id = ?::uuid
                """, trip, scheduleId, vehicle, TRIP);
    }

    private JsonNode create(String code, String plate, String template) throws Exception {
        String body = json.writeValueAsString(java.util.Map.of(
                "vehicleCode", code, "licensePlate", plate, "templateCode", template));
        return read(mvc.perform(post(VEHICLES).with(admin()).with(csrf())
                        .contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(header().exists("Location"))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")))
                .andReturn().getResponse().getContentAsString());
    }

    private JsonNode read(String response) throws Exception {
        return json.readTree(response);
    }

    private static RequestPostProcessor admin() {
        return user("admin").roles("ADMINISTRATOR");
    }
}
