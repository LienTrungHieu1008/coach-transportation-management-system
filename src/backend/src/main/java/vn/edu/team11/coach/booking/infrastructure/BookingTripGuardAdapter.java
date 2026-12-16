package vn.edu.team11.coach.booking.infrastructure;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.team11.coach.trip.contract.BookingTripGuardPort;

@Component
public class BookingTripGuardAdapter implements BookingTripGuardPort {
    private final JdbcTemplate jdbc;

    public BookingTripGuardAdapter(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public ProtectedAllocationFacts getProtectedAllocations(UUID tripId, Instant asOf) {
        Boolean writeTransaction = jdbc.queryForObject("""
                select current_setting('transaction_isolation') = 'read committed'
                   and current_setting('transaction_read_only') = 'off'
                """, Boolean.class);
        if (!Boolean.TRUE.equals(writeTransaction)) {
            throw new IllegalTransactionStateException("Booking guard requires a READ_COMMITTED write transaction");
        }

        return jdbc.queryForObject("""
                select count(*) > 0 as history,
                       count(*) filter (where status = 'Confirmed' and exists (
                           select 1 from seat_allocation a
                           where a.booking_id = b.booking_id and a.trip_id = b.trip_id
                             and a.kind = 'Confirmed' and a.released_at is null
                       )) as confirmed,
                       count(*) filter (where status = 'Pending' and exists (
                           select 1 from seat_allocation a
                           where a.booking_id = b.booking_id and a.trip_id = b.trip_id
                             and a.kind = 'Hold' and a.released_at is null and a.expires_at > ?
                       )) as held
                from booking b
                where trip_id = ?
                """, (rs, row) -> {
                    long confirmed = rs.getLong("confirmed");
                    long held = rs.getLong("held");
                    return new ProtectedAllocationFacts(rs.getBoolean("history"), confirmed > 0 || held > 0,
                            confirmed, held);
                }, OffsetDateTime.ofInstant(asOf, ZoneOffset.UTC), tripId);
    }
}
