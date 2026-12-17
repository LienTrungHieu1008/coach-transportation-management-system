package vn.edu.team11.coach.booking.infrastructure;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Isolation;
import vn.edu.team11.coach.booking.application.BookingHistoryService;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.team11.coach.booking.contract.BookingQueryPort;
import vn.edu.team11.coach.booking.contract.BookingTicketRetrievalException;
import vn.edu.team11.coach.booking.contract.TripTicketCounts;

@Repository
public class BookingTicketQueries implements BookingQueryPort {
    private final JdbcTemplate jdbc;

    private final BookingHistoryService history;

    public BookingTicketQueries(JdbcTemplate jdbc, BookingHistoryService history) {
        this.jdbc = jdbc;
        this.history = history;
    }

    @Override
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public OwnedBookingFacts getOwnedBookingFacts(String reference, Requester requester) {
        return history.facts(reference, requester);
    }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
    public Map<UUID, TripTicketCounts> getTicketCountsByTripIds(List<UUID> tripIds) {
        Objects.requireNonNull(tripIds, "tripIds");
        var counts = new LinkedHashMap<UUID, TripTicketCounts>();
        for (UUID id : tripIds) {
            Objects.requireNonNull(id, "tripId");
            counts.put(id, new TripTicketCounts(0, 0));
        }
        if (counts.isEmpty()) return Map.of();
        String placeholders = String.join(",", Collections.nCopies(counts.size(), "?"));
        try {
            jdbc.query("""
                    select b.trip_id, count(*) filter (where t.status in ('Valid','CheckedIn')) as issued,
                        count(*) filter (where t.status = 'CheckedIn') as checked_in
                    from ticket t join booking_seat s on s.booking_seat_id = t.booking_seat_id
                    join booking b on b.booking_id = s.booking_id
                    where b.trip_id in (%s) group by b.trip_id
                    """.formatted(placeholders), r -> {
                long issued = r.getLong("issued"), checkedIn = r.getLong("checked_in");
                if (checkedIn < 0 || checkedIn > issued)
                    throw new BookingTicketRetrievalException("Invalid Ticket aggregates", null);
                counts.put(r.getObject("trip_id", UUID.class), new TripTicketCounts(issued, checkedIn));
            }, counts.keySet().toArray());
        } catch (DataAccessException failure) {
            throw new BookingTicketRetrievalException("Ticket aggregates unavailable", failure);
        }
        return Collections.unmodifiableMap(counts);
    }
}
