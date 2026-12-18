package vn.edu.team11.coach.trip.infrastructure;

import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@Transactional(isolation = Isolation.REPEATABLE_READ)
class Pa5TripDemoIT {
    private static final ZoneId VIETNAM = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final ClassPathResource SEED = new ClassPathResource("fixtures/pa5_trip_demo.sql");
    private static final List<String> STOPS = List.of(id(101), id(102), id(103), id(104));
    private static final String TRIPS = "/api/v1/trips";

    @Autowired private JdbcTemplate jdbc;
    @Autowired private DataSource dataSource;
    @Autowired private MockMvc mvc;
    @Autowired private ObjectMapper json;
    @MockitoBean(name = "bookingClock") private Clock bookingClock;

    // All requests run through Spring Security and the real repositories, in this test's rollback transaction.
    @ParameterizedTest
    @CsvSource({
            "501,06:00,70000,55000,100000",
            "502,09:00,65000,50000,95000",
            "503,13:00,95000,85000,145000",
            "504,22:30,80000,65000,120000"
    })
    void detailsHaveEveryScheduledStopAndOnlyConsecutiveFares(
            int tripSuffix, LocalTime departureTime, long firstFare, long secondFare, long thirdFare)
            throws Exception {
        var before = bookingAndAccountCounts();
        LocalDate day = seed();
        Instant firstDeparture = day.atTime(departureTime).atZone(VIETNAM).toInstant();
        String tripId = id(tripSuffix);
        assertThat(jdbc.queryForObject("""
                select count(*) from trip t join schedule s using (schedule_id, route_id)
                where t.trip_id = ? and t.route_id = ? and t.departure_date = ?
                  and s.schedule_id = ? and s.operating_days = 'DAILY' and s.first_stop_departure_time = ?
                """, Integer.class, UUID.fromString(tripId), UUID.fromString(id(1)), day,
                UUID.fromString(id(tripSuffix - 100)), departureTime)).isOne();
        JsonNode details = read(segment(TRIPS + "/" + tripId, 0, 2));
        assertThat(details.path("status").asText()).isEqualTo("Scheduled");
        assertThat(details.at("/bookingEligibility/allowed").asBoolean()).isTrue();
        assertThat(details.path("bookingClosesAt").asText()).isEqualTo(firstDeparture.minusSeconds(1800).toString());

        JsonNode stops = details.required("stops");
        assertThat(stops.size()).isEqualTo(4);
        checkStop(stops, 0, null, firstDeparture);
        checkStop(stops, 1, firstDeparture.plusSeconds(110 * 60), firstDeparture.plusSeconds(120 * 60));
        checkStop(stops, 2, firstDeparture.plusSeconds(195 * 60), firstDeparture.plusSeconds(205 * 60));
        checkStop(stops, 3, firstDeparture.plusSeconds(375 * 60), null);

        // P05 filters non-consecutive fare rows from its DTO. Also check their absence in storage.
        assertThat(jdbc.queryForObject("select count(*) from leg_fare where trip_id = ?",
                Integer.class, UUID.fromString(tripId))).isEqualTo(3);
        var fares = details.required("legFares");
        assertThat(fares.size()).isEqualTo(3);
        var expected = List.of(firstFare, secondFare, thirdFare);
        for (int i = 0; i < fares.size(); i++) {
            assertThat(fares.get(i).required("fromStopId").asText()).isEqualTo(STOPS.get(i));
            assertThat(fares.get(i).required("toStopId").asText()).isEqualTo(STOPS.get(i + 1));
            assertThat(fares.get(i).required("fareAmountVnd").longValue()).isEqualTo(expected.get(i));
        }
        assertThat(details.at("/selectedSegment/fareAmountVnd").longValue()).isEqualTo(firstFare + secondFare);
        JsonNode overlapping = read(segment(TRIPS + "/" + tripId, 1, 3));
        assertThat(overlapping.at("/selectedSegment/fareAmountVnd").longValue()).isEqualTo(secondFare + thirdFare);
        assertThat(bookingAndAccountCounts()).isEqualTo(before);
    }

    @Test
    void eachPublicSeatMapUsesOnlyTheAssignedVehiclesPhysicalSeats() throws Exception {
        var before = bookingAndAccountCounts();
        LocalDate day = seed();
        when(bookingClock.instant()).thenReturn(day.minusDays(1).atStartOfDay(VIETNAM).toInstant());
        var templates = List.of("SEATED_29", "SEATED_45", "LIMO_16", "SLEEPER_34");
        var capacities = List.of(29, 45, 16, 34);
        Set<String> fleetSeatIds = new HashSet<>();
        int expectedSeatId = 1001;
        for (int i = 0; i < templates.size(); i++) {
            var vehicleId = UUID.fromString(id(201 + i));
            int capacity = capacities.get(i);
            assertThat(jdbc.queryForObject("select capacity from vehicle where vehicle_id = ? and layout_template = ?",
                    Integer.class, vehicleId, templates.get(i))).isEqualTo(capacity);
            var dbSeats = jdbc.queryForList("""
                    select physical_seat_id::text from physical_seat where vehicle_id = ?
                    order by deck, seat_row, seat_column
                    """, String.class, vehicleId);
            assertThat(dbSeats).hasSize(capacity).doesNotHaveDuplicates();
            assertThat(fleetSeatIds).doesNotContainAnyElementsOf(dbSeats);
            fleetSeatIds.addAll(dbSeats);

            String path = TRIPS + "/" + id(501 + i);
            JsonNode details = read(get(path));
            assertThat(details.at("/vehicle/id").asText()).isEqualTo(vehicleId.toString());
            assertThat(details.at("/vehicle/seatLayoutId").asText()).isEqualTo(id(301 + i));
            JsonNode availability = read(segment(path + "/seat-availability", 1, 3));
            assertThat(availability.at("/layout/id").asText()).isEqualTo(id(301 + i));
            var layout = availability.at("/layout/seats");
            assertThat(layout.findValuesAsText("physicalSeatId")).containsExactlyElementsOf(dbSeats);
            // Match each persisted physical ID to the manifest's label and position, including both decks.
            List<SeatPosition> positions = expectedPositions(capacity);
            assertThat(positions).hasSize(capacity);
            for (int index = 0; index < capacity; index++) {
                JsonNode seat = layout.get(index);
                SeatPosition position = positions.get(index);
                assertThat(seat.required("physicalSeatId").asText()).isEqualTo(id(expectedSeatId++));
                assertThat(seat.required("label").asText()).isEqualTo(position.label());
                assertThat(seat.required("deck").intValue()).isEqualTo(position.deck());
                assertThat(seat.required("row").intValue()).isEqualTo(position.row());
                assertThat(seat.required("column").intValue()).isEqualTo(position.column());
            }
            var states = availability.required("seats");
            assertThat(states.findValuesAsText("physicalSeatId")).containsExactlyElementsOf(dbSeats);
            assertThat(states.findValuesAsText("status")).hasSize(capacity).containsOnly("FREE");
        }
        assertThat(bookingAndAccountCounts()).isEqualTo(before);
    }

    @Test
    @Sql("/fixtures/trip_demo.sql")
    void catalogueAndBoardingDateSearchWorkAlongsideThePa4RegressionFixture() throws Exception {
        var before = bookingAndAccountCounts();
        LocalDate day = seed();
        assertThat(bookingAndAccountCounts()).isEqualTo(before);
        JsonNode catalogue = read(get("/api/v1/stops"));
        assertThat(catalogue.required("items").findValuesAsText("id")).containsAll(STOPS)
                .contains("22222222-2222-4222-8222-222222222222");
        JsonNode allTrips = read(segment(TRIPS, 0, 3).param("boardingDate", day.toString()));
        assertThat(allTrips.required("items").findValuesAsText("tripId"))
                .containsExactly(id(501), id(502), id(503), id(504));
        for (JsonNode item : allTrips.required("items")) {
            assertThat(item.at("/route/name").asText()).startsWith("DEMO ONLY -");
            assertThat(item.required("vehicleType").asText()).startsWith("DEMO ONLY -");
        }
        JsonNode daytime = read(segment(TRIPS, 1, 3).param("boardingDate", day.toString()));
        assertThat(daytime.required("items").findValuesAsText("tripId")).containsExactly(id(501), id(502), id(503));
        JsonNode overnight = read(segment(TRIPS, 1, 3).param("boardingDate", day.plusDays(1).toString()));
        assertThat(overnight.required("items").findValuesAsText("tripId")).containsExactly(id(504));
        JsonNode item = overnight.required("items").get(0);
        assertThat(item.required("fareAmountVnd").longValue()).isEqualTo(185000);
        assertThat(item.required("boardingTime").asText())
                .isEqualTo(day.plusDays(1).atTime(0, 30).atZone(VIETNAM).toInstant().toString());
        assertThat(item.required("alightingTime").asText())
                .isEqualTo(day.plusDays(1).atTime(4, 45).atZone(VIETNAM).toInstant().toString());
        assertThat(bookingAndAccountCounts()).isEqualTo(before);
    }

    private List<Long> bookingAndAccountCounts() {
        return jdbc.queryForList("""
                select count(*) from identity_account union all select count(*) from booking
                union all select count(*) from booking_seat union all select count(*) from seat_allocation
                """, Long.class);
    }

    @Test
    void overnightSeatMapClosesAtFirstStopCutoffEvenWhenBoardingAfterMidnight() throws Exception {
        LocalDate day = seed();
        var cutoff = day.atTime(22, 0).atZone(VIETNAM).toInstant();
        String path = TRIPS + "/" + id(504) + "/seat-availability";
        when(bookingClock.instant()).thenReturn(cutoff.minusNanos(1000));
        assertThat(read(segment(path, 1, 3)).required("bookingClosesAt").asText()).isEqualTo(cutoff.toString());
        when(bookingClock.instant()).thenReturn(cutoff);
        mvc.perform(segment(path, 1, 3)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("TRIP_NOT_BOOKABLE"));
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void aLateFareInsertFailureRollsBackTheWholeAtomicSeed() throws Exception {
        // Only this session sees the rejecting fare table; seed execution uses one transaction.
        try (var connection = dataSource.getConnection()) {
            assertThat(connection.getAutoCommit()).isTrue();
            var session = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
            session.execute("""
                    create temporary table leg_fare (like public.leg_fare including all,
                        constraint pa5_it_reject_fare check (false))
                    """);
            try {
                connection.setAutoCommit(false);
                String sql = SEED.getContentAsString(StandardCharsets.UTF_8);
                var conflict = catchThrowableOfType(() -> session.execute(sql), DataIntegrityViolationException.class);
                assertThat(conflict).isNotNull();
                assertThat(conflict.getMostSpecificCause()).isInstanceOfSatisfying(SQLException.class,
                        error -> assertThat(error.getSQLState()).isEqualTo("23514"));
                assertThat(conflict.getMostSpecificCause()).hasMessageContaining("pa5_it_reject_fare");
            } finally {
                connection.rollback();
                connection.setAutoCommit(true);
            }
            try {
                session.execute("drop table pg_temp.leg_fare");
            } finally {
                assertThat(jdbc.queryForObject("""
                        select (select count(*) from route where route_id = ?)
                             + (select count(*) from vehicle where vehicle_id = ?)
                             + (select count(*) from trip where trip_id = ?)
                        """, Long.class, UUID.fromString(id(1)), UUID.fromString(id(201)),
                        UUID.fromString(id(504)))).isZero();
            }
        }
    }

    private LocalDate seed() throws Exception {
        jdbc.execute(SEED.getContentAsString(StandardCharsets.UTF_8));
        // Transaction time is identical to the seed's even if Vietnam midnight passes during the test.
        return jdbc.queryForObject("select (current_timestamp at time zone 'Asia/Ho_Chi_Minh')::date + 1",
                LocalDate.class);
    }

    private JsonNode read(MockHttpServletRequestBuilder request) throws Exception {
        var response = mvc.perform(request).andExpect(status().isOk()).andReturn().getResponse();
        return json.readTree(response.getContentAsByteArray());
    }

    private static void checkStop(JsonNode stops, int index, Instant arrival, Instant departure) {
        var stop = stops.get(index);
        assertThat(stop.at("/stop/id").asText()).isEqualTo(STOPS.get(index));
        assertThat(stop.required("index").intValue()).isEqualTo(index);
        assertThat(stop.required("plannedArrivalTime").textValue())
                .isEqualTo(arrival == null ? null : arrival.toString());
        assertThat(stop.required("plannedDepartureTime").textValue())
                .isEqualTo(departure == null ? null : departure.toString());
    }

    private record SeatPosition(String label, int deck, int row, int column) {}

    private static List<SeatPosition> expectedPositions(int capacity) {
        var result = new ArrayList<SeatPosition>(capacity);
        switch (capacity) {
            case 29 -> addDeck(result, "S", 0, 6, List.of(0, 1, 3, 4), List.of(0, 1, 2, 3, 4));
            case 45 -> addDeck(result, "S", 0, 10, List.of(0, 1, 3, 4), List.of(0, 1, 2, 3, 4));
            case 16 -> addDeck(result, "S", 0, 4, List.of(0, 2, 3), List.of(0, 1, 2, 3));
            case 34 -> {
                addDeck(result, "L", 0, 5, List.of(0, 2, 4), List.of(0, 4));
                addDeck(result, "U", 1, 5, List.of(0, 2, 4), List.of(0, 4));
            }
            default -> throw new IllegalArgumentException("Unexpected demo capacity " + capacity);
        }
        return result;
    }

    private static void addDeck(List<SeatPosition> result, String labelPrefix, int deck,
                                int lastRow, List<Integer> columns, List<Integer> lastRowColumns) {
        int number = 1;
        for (int row = 0; row <= lastRow; row++) {
            for (int column : row == lastRow ? lastRowColumns : columns) {
                result.add(new SeatPosition(labelPrefix + "%02d".formatted(number++), deck, row, column));
            }
        }
    }

    private static MockHttpServletRequestBuilder segment(String path, int from, int to) {
        return get(path).param("fromStopId", STOPS.get(from)).param("toStopId", STOPS.get(to));
    }

    private static String id(int suffix) {
        return "21000000-0000-4000-8000-%012d".formatted(suffix);
    }
}
