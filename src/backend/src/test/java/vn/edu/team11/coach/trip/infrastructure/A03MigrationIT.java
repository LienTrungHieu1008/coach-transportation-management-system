package vn.edu.team11.coach.trip.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.UUID;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest
class A03MigrationIT {
    @Autowired DataSource dataSource;
    @Autowired JdbcTemplate jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    @Test void legacyScheduleAndTripSurviveUpgradeAndReceiveCanonicalCode() {
        String schema = "a03_upgrade_" + UUID.randomUUID().toString().replace("-", "");
        UUID route = UUID.randomUUID();
        UUID schedule = UUID.randomUUID();
        UUID vehicle = UUID.randomUUID();
        UUID trip = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID otherTrip = UUID.fromString("00000000-0000-0000-0000-000000000002");
        try {
            Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).target("4").load().migrate();
            jdbc.update("INSERT INTO " + schema + ".route(route_id, route_code, route_name) VALUES (?, ?, 'Legacy')",
                    route, "R-" + route);
            jdbc.update("""
                    INSERT INTO %s.vehicle(vehicle_id, vehicle_code, license_plate, vehicle_type,
                                           capacity, layout_template, seat_layout_id)
                    VALUES (?, ?, ?, 'Coach', 1, 'Legacy', ?)
                    """.formatted(schema), vehicle, "V-" + vehicle, "P-" + vehicle, UUID.randomUUID());
            jdbc.update("INSERT INTO " + schema + ".schedule(schedule_id, route_id, operating_days, first_stop_departure_time) "
                    + "VALUES (?, ?, 'DAILY', TIME '08:00')", schedule, route);
            jdbc.update("""
                    INSERT INTO %s.trip(trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                    VALUES (?, ?, ?, ?, DATE '2026-12-21', 'Scheduled')
                    """.formatted(schema), trip, route, schedule, vehicle);
            jdbc.update("""
                    INSERT INTO %s.trip(trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                    VALUES (?, ?, ?, ?, DATE '2026-12-22', 'Scheduled')
                    """.formatted(schema), otherTrip, route, schedule, vehicle);
            Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).target("8").load().migrate();
            Flyway.configure().dataSource(dataSource).schemas(schema).defaultSchema(schema).load().migrate();
            assertThat(jdbc.queryForObject("SELECT trip_code FROM " + schema + ".trip WHERE trip_id = ?",
                    String.class, trip)).isEqualTo("TRP-000001");
            assertThat(jdbc.queryForObject("SELECT trip_code FROM " + schema + ".trip WHERE trip_id = ?",
                    String.class, otherTrip)).isEqualTo("TRP-000002");
            jdbc.queryForObject("SELECT setval('" + schema + ".a03_trip_code_sequence', 999999, true)", Long.class);
            UUID stopA = UUID.randomUUID();
            UUID stopB = UUID.randomUUID();
            jdbc.update("INSERT INTO " + schema + ".stop(stop_id, stop_name, address) VALUES (?, 'A', 'A'), (?, 'B', 'B')",
                    stopA, stopB);
            jdbc.update("INSERT INTO " + schema + ".route_stop(route_id, stop_id, stop_order) VALUES (?, ?, 0), (?, ?, 1)",
                    route, stopA, route, stopB);
            UUID overflowTrip = UUID.fromString("00000000-0000-0000-0000-000000000003");
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                jdbc.execute("SET LOCAL search_path TO " + schema + ", public");
                jdbc.update("""
                        INSERT INTO %s.trip(trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                        VALUES (?, ?, ?, ?, DATE '2026-12-23', 'Scheduled')
                        """.formatted(schema), overflowTrip, route, schedule, vehicle);
            });
            assertThat(jdbc.queryForObject("SELECT trip_code FROM " + schema + ".trip WHERE trip_id = ?",
                    String.class, overflowTrip)).isEqualTo("TRP-1000000");
            assertThat(jdbc.queryForObject("SELECT operating_start_date FROM " + schema
                    + ".schedule WHERE schedule_id = ?", java.sql.Date.class, schedule)).isNull();
            assertThat(jdbc.queryForObject("SELECT count(*) FROM " + schema
                    + ".trip WHERE trip_id = ?", Integer.class, trip)).isEqualTo(1);
            assertThatThrownBy(() -> jdbc.update("UPDATE " + schema
                    + ".trip SET departure_date = DATE '2026-12-21' WHERE trip_id = ?", otherTrip))
                    .isInstanceOf(DuplicateKeyException.class);
        } finally {
            jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
        }
    }
}
