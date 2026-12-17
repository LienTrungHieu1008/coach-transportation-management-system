package vn.edu.team11.coach.trip.infrastructure;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.booking.contract.BookingQueryPort;
import vn.edu.team11.coach.booking.contract.TripTicketCounts;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Filters;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.aop.support.AopUtils.isAopProxy;
import static vn.edu.team11.coach.trip.TripSearchTestData.*;

/** Real Trip SQL and proxied service; Booking provider is test-only, not P09 integration. */
@SpringBootTest(properties = {
        "spring.flyway.schemas=a02_s01_snapshot_it",
        "spring.flyway.default-schema=a02_s01_snapshot_it",
        "spring.datasource.hikari.schema=a02_s01_snapshot_it"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Import(UpcomingDeparturesSnapshotIT.ProviderConfiguration.class)
@Sql(scripts = "/fixtures/trip_demo.sql", config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
@Sql(scripts = "/fixtures/trip_snapshot_cleanup.sql", executionPhase = Sql.ExecutionPhase.AFTER_TEST_METHOD,
        config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
@org.junit.jupiter.api.TestInstance(org.junit.jupiter.api.TestInstance.Lifecycle.PER_CLASS)
class UpcomingDeparturesSnapshotIT {
    @Autowired private UpcomingDeparturesService service;
    @Autowired private JdbcTemplate jdbc;

    @AfterAll void dropOwnedSchema() {
        jdbc.execute("DROP SCHEMA a02_s01_snapshot_it CASCADE");
    }

    @Test void realTripReadAndTestOnlyTicketReadShareReadOnlyRepeatableReadSnapshot() {
        assertThat(isAopProxy(service)).isTrue();
        var result = service.list(new Filters(DATE, DATE, null, null));
        assertThat(result.items()).extracting(item -> item.tripId()).containsExactly(DAY, NIGHT);
        assertThat(result.items()).allSatisfy(item -> {
            assertThat(item.status().name()).isEqualTo("Scheduled");
            assertThat(item.ticketStatisticsAvailable()).isTrue();
            assertThat(item.confirmedIssuedTicketCount()).isZero();
        });
        assertThat(jdbc.queryForObject("SELECT status FROM trip WHERE trip_id = ?", String.class, DAY))
                .as("a new transaction sees the test writer's commit").isEqualTo("Cancelled");
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ProviderConfiguration {
        @Bean
        @Primary
        BookingQueryPort testOnlyTicketProvider(JdbcTemplate jdbc, PlatformTransactionManager transactions) {
            return new BookingQueryPort() {
                @Override
                public OwnedBookingFacts getOwnedBookingFacts(String bookingReference, Requester requesterContext) {
                    throw new UnsupportedOperationException("This fixture only provides ticket counts.");
                }

                @Override
                public Map<UUID, TripTicketCounts> getTicketCountsByTripIds(List<UUID> tripIds) {
                    assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
                    assertThat(jdbc.queryForObject("SHOW transaction_isolation", String.class)).isEqualTo("repeatable read");
                    assertThat(jdbc.queryForObject("SHOW transaction_read_only", String.class)).isEqualTo("on");
                    int readerConnection = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                    assertThat(jdbc.queryForObject("SELECT status FROM trip WHERE trip_id = ?", String.class, DAY))
                            .isEqualTo("Scheduled");
                    try (var executor = Executors.newSingleThreadExecutor()) {
                        var writer = executor.submit(() -> new TransactionTemplate(transactions).execute(status -> {
                            int writerConnection = jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class);
                            assertThat(jdbc.update("UPDATE trip SET status = 'Cancelled' WHERE trip_id = ?", DAY)).isEqualTo(1);
                            return writerConnection;
                        }));
                        assertThat(writer.get(15, TimeUnit.SECONDS)).isNotEqualTo(readerConnection);
                    } catch (Exception exception) {
                        throw new IllegalStateException("Test writer did not commit", exception);
                    }
                    assertThat(jdbc.queryForObject("SELECT status FROM trip WHERE trip_id = ?", String.class, DAY))
                            .as("Ticket provider still sees the Trip repository snapshot")
                            .isEqualTo("Scheduled");
                    return tripIds.stream().collect(Collectors.toMap(Function.identity(),
                            ignored -> new TripTicketCounts(0, 0)));
                }
            };
        }
    }
}
