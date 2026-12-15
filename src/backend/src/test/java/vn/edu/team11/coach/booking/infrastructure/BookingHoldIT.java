package vn.edu.team11.coach.booking.infrastructure;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

import javax.sql.DataSource;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.test.web.servlet.MockMvc;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.booking.application.BookingExpiryService;
import vn.edu.team11.coach.booking.application.BookingHoldService;
import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.domain.BookingSelection;
import vn.edu.team11.coach.booking.domain.BookingStatus;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.when;

@SpringBootTest(properties = {
        "spring.flyway.schemas=booking_p08_test", "spring.flyway.default-schema=booking_p08_test",
        "spring.datasource.hikari.schema=booking_p08_test", "spring.flyway.target=6",
        "booking.expiry.cleanup.enabled=false"
})
@AutoConfigureMockMvc
@Import(BookingHoldIT.Inputs.class)
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BookingHoldIT {
    private static final UUID PASSENGER = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1");
    private static final UUID OTHER = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa2");
    private static final UUID TRIP = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID A = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID B = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID C = UUID.fromString("99999999-9999-4999-8999-999999999999");
    private static final UUID SEAT = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final UUID SECOND = UUID.fromString("88888888-8888-4888-8888-888888888888");
    private static final UUID VEHICLE = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final Instant NOW = Instant.parse("2026-11-19T00:08:00Z");
    private final AtomicReference<Instant> time = new AtomicReference<>(NOW);
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired BookingHoldService service;
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired BookingExpiryService expiry;
    @Autowired Hooks hooks;
    @Autowired PlatformTransactionManager transactions;
    @MockitoBean(name = "bookingClock") Clock clock;

    @BeforeAll
    void migrateAfterSeedingLegacyBookingsWithoutChangingHistory() {
        new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                new ClassPathResource("fixtures/trip_demo.sql"),
                new ClassPathResource("fixtures/booking_availability.sql")).execute(dataSource);
        long before = jdbc.queryForObject("select count(*) from booking", Long.class);
        assertThat(before).isPositive();
        Flyway.configure()
                .dataSource(dataSource)
                .schemas("booking_p08_test")
                .defaultSchema("booking_p08_test")
                .target("8")
                .load()
                .migrate();
        assertThat(jdbc.queryForObject("select count(*) from booking where booking_reference is not null", Long.class))
                .isEqualTo(before);
        assertThat(jdbc.queryForObject("""
                select count(*) from booking
                where booking_reference = 'BK-' || upper(replace(booking_id::text, '-', ''))
                """, Long.class)).isEqualTo(before);
        assertThat(jdbc.queryForObject("select count(*) from booking where contact_name is not null", Long.class)).isZero();
    }

    @AfterAll
    void dropOwnedSchema() {
        jdbc.execute("drop schema booking_p08_test cascade");
    }

    @BeforeEach
    void seed() {
        jdbc.execute("truncate identity_account, route, stop, vehicle cascade");
        new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                new ClassPathResource("fixtures/trip_demo.sql")).execute(dataSource);
        when(clock.instant()).thenAnswer(invocation -> time.get());
        time.set(NOW);
        hooks.fare.set(250000);
        hooks.afterLock = () -> {};
    }

    @Test
    void previewDoesNotWriteAndCreationPersistsEverySnapshotAndFixedExpiry() {
        var selection = selection(A, C, "Huy", "Linh");
        assertThat(service.preview(PASSENGER, selection).totalAmountVnd()).isEqualTo(500000);
        assertThat(count("booking")).isZero();
        var created = service.create(PASSENGER, selection, 500000, UUID.randomUUID());
        assertThat(created.created()).isTrue();
        assertThat(created.booking().expiresAt()).isEqualTo(Instant.parse("2026-11-19T00:18:00Z"));
        assertThat(created.booking().bookingReference()).matches("BK-[0-9A-F]{32}");
        assertThat(count("booking_seat")).isEqualTo(2);
        assertThat(count("seat_allocation")).isEqualTo(2);
        assertThat(jdbc.queryForObject("select contact_name from booking", String.class)).isEqualTo("Huy");
        assertThat(jdbc.queryForList("select traveller_name from booking_seat order by traveller_name", String.class))
                .containsExactly("Huy", "Linh");
        assertThat(jdbc.queryForObject("select count(*) from booking_seat where seat_label is not null", Long.class))
                .isEqualTo(2);
    }

    @Test
    void httpReplayReturns201WithoutCreatingOrExtendingTheHold() throws Exception {
        UUID key = UUID.randomUUID();
        String body = json.writeValueAsString(java.util.Map.of("tripId", TRIP, "fromStopId", A, "toStopId", C,
                "seats", List.of(java.util.Map.of("physicalSeatId", SEAT, "travellerName", "Huy")),
                "expectedTotalAmountVnd", 250000));
        String bookingId = null;
        for (int attempt = 0; attempt < 3; attempt++) {
            if (attempt == 1) time.set(NOW.plusSeconds(60));
            if (attempt == 2) {
                time.set(NOW.plusSeconds(600));
                assertThat(expiry.expireDueBookings()).isEqualTo(1);
            }
            var result = mvc.perform(post("/api/v1/bookings").with(user(PASSENGER.toString()).roles("PASSENGER"))
                            .with(csrf()).header("Idempotency-Key", key).contentType("application/json").content(body))
                    .andExpect(status().isCreated()).andExpect(header().string("Cache-Control", "no-store"))
                    .andExpect(jsonPath("$.status").value(attempt == 2 ? "Expired" : "Pending"))
                    .andExpect(jsonPath("$.expiresAt").value(NOW.plusSeconds(600).toString())).andReturn();
            var response = json.readTree(result.getResponse().getContentAsString());
            if (bookingId == null) bookingId = response.get("bookingId").asText();
            assertThat(response.get("bookingId").asText()).isEqualTo(bookingId);
            assertThat(count("booking")).isEqualTo(1);
            assertThat(count("booking_seat")).isEqualTo(1);
            assertThat(count("seat_allocation")).isEqualTo(1);
        }
        mvc.perform(post("/api/v1/bookings").with(user(PASSENGER.toString()).roles("PASSENGER")).with(csrf())
                        .header("Idempotency-Key", key).contentType("application/json").content(body.replace("Huy", "Linh")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("IDEMPOTENCY_CONFLICT"));
        assertThat(count("booking")).isEqualTo(1);
    }

    @Test
    void acceptsSixDistinctSeatsAndKeepsEqualFareSnapshots() {
        var seats = jdbc.queryForList("select physical_seat_id from physical_seat where vehicle_id = ? order by physical_seat_id",
                UUID.class, VEHICLE).stream().map(id -> new BookingSelection.Seat(id, "Traveller")).toList();
        assertThat(seats).hasSize(6);
        var created = service.create(PASSENGER, new BookingSelection(TRIP, A, C, seats), 1500000, UUID.randomUUID());
        assertThat(created.booking().totalAmountVnd()).isEqualTo(1500000);
        assertThat(count("booking_seat")).isEqualTo(6);
        assertThat(count("seat_allocation")).isEqualTo(6);
        assertThat(jdbc.queryForObject("select count(*) from booking_seat where fare_amount_vnd = 250000", Long.class))
                .isEqualTo(6);
    }

    @Test
    void concurrentOverlappingRequestsHaveExactlyOneWinnerButAdjacentSegmentsBothSucceed() throws Exception {
        var outcomes = race(() -> create(PASSENGER, A, C, UUID.randomUUID()),
                () -> create(OTHER, B, C, UUID.randomUUID()));
        assertThat(outcomes).containsExactlyInAnyOrder("CREATED", "SEAT_CONFLICT");
        assertThat(count("booking")).isEqualTo(1);
        jdbc.execute("truncate booking cascade");
        assertThat(race(() -> create(PASSENGER, A, B, UUID.randomUUID()),
                () -> create(OTHER, B, C, UUID.randomUUID()))).containsOnly("CREATED");
        assertThat(count("booking")).isEqualTo(2);
    }

    @Test
    void sameKeyConcurrencyReturnsOneBookingAndDifferentPayloadIsRejected() throws Exception {
        UUID key = UUID.randomUUID();
        assertThat(race(() -> create(PASSENGER, A, C, key), () -> create(PASSENGER, A, C, key)))
                .containsExactlyInAnyOrder("CREATED", "REPLAYED");
        assertThat(count("booking")).isEqualTo(1);
        var replay = service.create(PASSENGER, selection(A, C, "Huy"), 250000, key);
        assertThatThrownBy(() -> service.create(PASSENGER, selection(A, C, "Other name"), 250000, key))
                .isInstanceOfSatisfying(BookingProblem.class, e -> assertThat(e.code()).isEqualTo("IDEMPOTENCY_CONFLICT"));
        time.set(NOW.plusSeconds(600));
        assertThat(create(OTHER, A, C, UUID.randomUUID())).isEqualTo("CREATED");
        assertThat(expiry.expireDueBookings()).isEqualTo(1);
        var expired = service.create(PASSENGER, selection(A, C, "Huy"), 250000, key);
        assertThat(expired.booking().status()).isEqualTo(BookingStatus.Expired);
        assertThat(expired.booking().bookingId()).isEqualTo(replay.booking().bookingId());
        assertThat(expired.booking().expiresAt()).isEqualTo(NOW.plusSeconds(600));
        assertThat(count("booking")).isEqualTo(2);
    }

    @Test
    void rollbackRemovesBookingEverySeatAllocationAndRetryKey() {
        UUID key = UUID.randomUUID();
        jdbc.execute("alter table booking_seat add constraint reject_test_name check (traveller_name <> 'Fail')");
        try {
            assertThatThrownBy(() -> service.create(PASSENGER, selection(A, C, "Huy", "Fail"), 500000, key))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class);
            assertThat(count("booking")).isZero();
            assertThat(count("booking_seat")).isZero();
            assertThat(count("seat_allocation")).isZero();
        } finally {
            jdbc.execute("alter table booking_seat drop constraint reject_test_name");
        }
        assertThat(service.create(PASSENGER, selection(A, C, "Huy", "Linh"), 500000, key).created()).isTrue();
    }

    @Test
    void priceAndCutoffAreCheckedAfterWaitingAndHoldStartsAfterLock() {
        hooks.fare.set(260000);
        assertThat(create(PASSENGER, A, C, UUID.randomUUID())).isEqualTo("PRICE_CHANGED");
        assertThat(count("booking")).isZero();
        hooks.fare.set(250000);
        hooks.afterLock = () -> time.set(NOW.plusSeconds(60));
        var created = service.create(PASSENGER, selection(A, C, "Huy"), 250000, UUID.randomUUID());
        assertThat(created.booking().expiresAt()).isEqualTo(NOW.plusSeconds(660));
        jdbc.execute("truncate booking cascade");
        hooks.afterLock = () -> time.set(Instant.parse("2026-11-20T01:30:00Z"));
        assertThat(create(PASSENGER, A, C, UUID.randomUUID())).isEqualTo("TRIP_NOT_BOOKABLE");
        assertThat(count("booking")).isZero();
    }

    @Test
    void vehicleLockSerializesDeactivationAndPreservesAnAlreadyCreatedHold() throws Exception {
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var deactivation = executor.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                jdbc.queryForObject("select vehicle_id from vehicle where vehicle_id = ? for update", UUID.class, VEHICLE);
                locked.countDown();
                await(release);
                jdbc.update("update vehicle set is_active = false where vehicle_id = ?", VEHICLE);
                return null;
            }));
            await(locked);
            try (var creator = Executors.newSingleThreadExecutor()) {
                var result = creator.submit(() -> create(PASSENGER, A, C, UUID.randomUUID()));
                release.countDown();
                deactivation.get(10, TimeUnit.SECONDS);
                assertThat(result.get(10, TimeUnit.SECONDS)).isEqualTo("ESSENTIAL_DATA_INCOMPLETE");
            }
        } finally {
            release.countDown();
        }
        assertThat(count("booking")).isZero();
        jdbc.update("update vehicle set is_active = true where vehicle_id = ?", VEHICLE);
        var created = service.create(PASSENGER, selection(A, C, "Huy"), 250000, UUID.randomUUID());
        jdbc.update("update vehicle set is_active = false where vehicle_id = ?", VEHICLE);
        assertThat(jdbc.queryForObject("select status from booking where booking_id = ?", String.class,
                created.booking().bookingId())).isEqualTo("Pending");
        assertThat(jdbc.queryForObject("select count(*) from seat_allocation where released_at is null", Long.class)).isEqualTo(1);
    }

    private String create(UUID passenger, UUID from, UUID to, UUID key) {
        try {
            return service.create(passenger, selection(from, to, "Huy"), 250000, key).created() ? "CREATED" : "REPLAYED";
        } catch (BookingProblem e) {
            return e.code();
        } catch (TripQueryException e) {
            return e.getCode().name();
        }
    }

    private BookingSelection selection(UUID from, UUID to, String... names) {
        var ids = List.of(SEAT, SECOND);
        return new BookingSelection(TRIP, from, to, java.util.stream.IntStream.range(0, names.length)
                .mapToObj(i -> new BookingSelection.Seat(ids.get(i), names[i])).toList());
    }

    private long count(String table) {
        return jdbc.queryForObject("select count(*) from " + table, Long.class);
    }

    private List<String> race(Callable<String> left, Callable<String> right) throws Exception {
        var start = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> { await(start); return left.call(); });
            var second = executor.submit(() -> { await(start); return right.call(); });
            start.countDown();
            return List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
        }
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("Test synchronization timed out");
        } catch (InterruptedException failure) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(failure);
        }
    }

    static class Hooks {
        final AtomicLong fare = new AtomicLong(250000);
        volatile Runnable afterLock = () -> {};
    }

    @TestConfiguration
    static class Inputs {
        @Bean Hooks hooks() { return new Hooks(); }

        @Bean @org.springframework.context.annotation.Primary
        BookingInputs.Passengers passengerInput() {
            return account -> new BookingInputs.Contact(account, "Huy", "huy@example.invalid", "0901234567", true, "PASSENGER");
        }

        @Bean @org.springframework.context.annotation.Primary
        BookingInputs.Trips tripInput(JdbcTemplate jdbc, TripQueryPort queries, Hooks hooks) {
            return new BookingInputs.Trips() {
                public UUID lockForBooking(UUID tripId) {
                    UUID vehicle = jdbc.queryForObject("select vehicle_id from trip where trip_id = ?", UUID.class, tripId);
                    jdbc.queryForObject("select vehicle_id from vehicle where vehicle_id = ? for update", UUID.class, vehicle);
                    jdbc.queryForObject("select trip_id from trip where trip_id = ? for update", UUID.class, tripId);
                    hooks.afterLock.run();
                    return vehicle;
                }

                public BookingInputs.TripFacts getBookingFacts(UUID tripId, UUID expectedVehicleId,
                        UUID from, UUID to, List<UUID> selectedSeatIds, Instant asOf) {
                    return new BookingInputs.TripFacts(queries.getSeatAvailabilityFacts(tripId, from, to, asOf),
                            jdbc.queryForObject("select planned_departure_time from trip_stop where trip_id = ? and stop_id = ?",
                                    java.time.OffsetDateTime.class, tripId, from).toInstant(),
                            jdbc.queryForObject("select planned_arrival_time from trip_stop where trip_id = ? and stop_id = ?",
                                    java.time.OffsetDateTime.class, tripId, to).toInstant(), hooks.fare.get());
                }
            };
        }
    }
}
