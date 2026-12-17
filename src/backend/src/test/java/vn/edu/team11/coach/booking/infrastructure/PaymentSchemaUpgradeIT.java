package vn.edu.team11.coach.booking.infrastructure;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import javax.sql.DataSource;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(properties = {"booking.expiry.cleanup.enabled=false", "booking.payment.recovery.enabled=false"})
class PaymentSchemaUpgradeIT {
    @Autowired DataSource dataSource;

    @Test
    void flywayUpgradesFromV8WithExistingBookings() throws Exception {
        String schema = "booking_flyway_" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = dataSource.getConnection()) {
            var isolated = new SingleConnectionDataSource(connection, true);
            try {
                Flyway.configure().dataSource(isolated).schemas(schema).defaultSchema(schema)
                        .target("8").load().migrate();
                connection.setSchema(schema);
                new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                        new ClassPathResource("fixtures/trip_demo.sql"),
                        new ClassPathResource("fixtures/booking_availability.sql")).populate(connection);
                var jdbc = new JdbcTemplate(isolated);
                var before = jdbc.queryForList("select booking_id, booking_reference, status from booking");
                assertThat(before).isNotEmpty();

                Flyway.configure().dataSource(isolated).schemas(schema).defaultSchema(schema).load().migrate();

                assertThat(jdbc.queryForList("select booking_id, booking_reference, status from booking"))
                        .containsExactlyInAnyOrderElementsOf(before);
                assertThat(jdbc.queryForList("""
                        select version from flyway_schema_history where success and version in ('9', '10', '11')
                        """, String.class)).containsExactlyInAnyOrder("9", "10", "11");
                assertThat(jdbc.queryForObject("select count(*) from refund_request", Long.class)).isZero();
                assertThat(jdbc.queryForObject("select count(*) from booking_cancellation", Long.class)).isZero();
            } finally {
                connection.setSchema("public");
                try (var statement = connection.createStatement()) {
                    statement.execute("drop schema if exists " + schema + " cascade");
                }
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void flywayV9SupportsFreshAndExistingV8Schemas(boolean historical) throws Exception {
        String schema = "p09_v9_" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = dataSource.getConnection()) {
            var isolated = new SingleConnectionDataSource(connection, true);
            var migration = Flyway.configure().dataSource(isolated).schemas(schema).defaultSchema(schema);
            var jdbc = new JdbcTemplate(isolated);
            String bookings = "select booking_id, booking_reference, status from " + schema + ".booking";
            List<java.util.Map<String,Object>> before = List.of();
            try {
                if (historical) {
                    migration.target("8").load().migrate();
                    connection.setSchema(schema);
                    new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                            new ClassPathResource("fixtures/trip_demo.sql"),
                            new ClassPathResource("fixtures/booking_availability.sql")).populate(connection);
                    before = jdbc.queryForList(bookings);
                    assertThat(before).isNotEmpty();
                }
                migration.target("9").load().migrate();
                assertThat(jdbc.queryForList(bookings)).containsExactlyInAnyOrderElementsOf(before);
                for (String table : List.of("payment_attempt", "payment_transaction", "payment_inbox",
                        "ticket", "ticket_check_in_audit", "reconciliation_case", "refund_request")) {
                    assertThat(jdbc.queryForObject("select count(*) from " + schema + "." + table, Long.class))
                            .isZero();
                }
            } finally {
                connection.setSchema("public");
                jdbc.execute("drop schema if exists " + schema + " cascade");
            }
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void upgradeKeepsHistory(boolean historical) throws Exception {
        String schema = "payment_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = dataSource.getConnection()) {
            var isolated = new SingleConnectionDataSource(connection, true);
            try {
                Flyway.configure().dataSource(isolated).schemas(schema).defaultSchema(schema).target("8").load().migrate();
                connection.setSchema(schema);
                var jdbc = new JdbcTemplate(isolated);
                if (historical) {
                    new ResourceDatabasePopulator(new ClassPathResource("fixtures/identity_accounts.sql"),
                            new ClassPathResource("fixtures/trip_demo.sql"),
                            new ClassPathResource("fixtures/booking_availability.sql")).populate(connection);
                    jdbc.update("""
                            insert into spring_session(primary_id,session_id,creation_time,last_access_time,
                                max_inactive_interval,expiry_time,principal_name) values (?,?,1,1,1800,9223372036854775807,?)
                            """, UUID.randomUUID().toString(), UUID.randomUUID().toString(), "historical-passenger");
                }
                var before = new LinkedHashMap<String, List<java.util.Map<String,Object>>>();
                for (String table : List.of("identity_account", "spring_session", "trip", "booking", "booking_seat", "seat_allocation"))
                    before.put(table, jdbc.queryForList("select * from " + table));
                new ResourceDatabasePopulator(new ClassPathResource("fixtures/booking_p09_schema_proposal.sql")).populate(connection);
                if (historical) {
                    UUID attempt=UUID.randomUUID(),money=UUID.randomUUID();
                    jdbc.update("""
                            insert into payment_attempt(attempt_id,booking_id,passenger_account_id,request_key,reference,
                                ordinal,amount_vnd,status,created_at,expires_at,ip_address,next_query_at)
                            select ?,booking_id,passenger_account_id,?, ?,1,total_amount_vnd,'Succeeded',hold_created_at,
                                expires_at,'127.0.0.1',expires_at from booking where status='Confirmed' order by booking_id limit 1
                            """,attempt,UUID.randomUUID(),attempt.toString().replace("-",""));
                    jdbc.update("insert into payment_transaction select ?,attempt_id,'12345',amount_vnd,created_at,created_at from payment_attempt",money);
                    jdbc.update("""
                            insert into refund_request select ?,a.booking_id,t.transaction_id,t.amount_vnd,'LEGACY_TEST',
                                'Completed',t.verified_at from payment_transaction t join payment_attempt a using(attempt_id)
                            """,UUID.randomUUID());
                    jdbc.update("""
                            insert into ticket(ticket_id,booking_seat_id,ticket_code,status,issued_at,checked_in_at,checked_in_by_staff_id)
                            select ?,s.booking_seat_id,?,'CheckedIn',b.hold_created_at,b.hold_created_at,b.passenger_account_id
                            from booking_seat s join booking b using(booking_id)
                            where b.status='Confirmed' order by s.booking_seat_id limit 1
                            """,UUID.randomUUID(),"TK-1234567890ABCDEF1234567890ABCDEF");
                    jdbc.update("insert into ticket_check_in_audit select ?,ticket_id,checked_in_by_staff_id,checked_in_at from ticket",
                            UUID.randomUUID());
                }
                var priorRefunds=jdbc.queryForList("select * from refund_request");
                var priorTickets=jdbc.queryForList("select * from ticket");
                var priorAudits=jdbc.queryForList("select * from ticket_check_in_audit");
                new ResourceDatabasePopulator(new ClassPathResource("fixtures/booking_p09_contract_upgrade.sql"),
                        new ClassPathResource("fixtures/booking_p10_schema_proposal.sql")).populate(connection);
                assertThat(jdbc.queryForList("select * from refund_request")).hasSize(priorRefunds.size());
                for (var row:priorRefunds) assertThat(jdbc.queryForList("select * from refund_request")).anySatisfy(actual -> {
                    assertThat(actual).containsAllEntriesOf(row);
                    assertThat(actual.get("idempotency_key")).isEqualTo("LEGACY:"+row.get("refund_id"));
                });
                for (var row:priorTickets) assertThat(jdbc.queryForList("select * from ticket")).anySatisfy(actual ->
                        assertThat(actual).containsAllEntriesOf(row));
                for (var row:priorAudits) assertThat(jdbc.queryForList("select * from ticket_check_in_audit")).anySatisfy(actual ->
                        assertThat(actual).containsAllEntriesOf(row));
                assertThat(jdbc.queryForObject("""
                        select count(*) from ticket_check_in_audit a join ticket t using(ticket_id,booking_id,trip_id)
                        join booking b using(booking_id,trip_id) where a.boarding_stop_id=b.from_stop_id
                        """,Long.class)).isEqualTo(historical?1:0);
                assertThat(jdbc.queryForObject("select count(*) from booking where fulfilled_by_transaction_id is not null",Long.class)).isZero();
                before.forEach((table, rows) -> {
                    var after = jdbc.queryForList("select * from " + table);
                    assertThat(after).hasSize(rows.size());
                    for (var row : rows) assertThat(after).anySatisfy(actual -> assertThat(actual).containsAllEntriesOf(row));
                });
                assertThat(jdbc.queryForObject("select count(*) from payment_attempt", Long.class)).isEqualTo(historical?1:0);
                assertThat(jdbc.queryForObject("select count(*) from ticket", Long.class)).isEqualTo(historical?1:0);
                assertThat(jdbc.queryForObject("select count(*) from booking where booking_reference is null", Long.class)).isZero();
            } finally {
                connection.setSchema("public");
                try (var statement = connection.createStatement()) { statement.execute("drop schema if exists " + schema + " cascade"); }
            }
        }
    }
}
