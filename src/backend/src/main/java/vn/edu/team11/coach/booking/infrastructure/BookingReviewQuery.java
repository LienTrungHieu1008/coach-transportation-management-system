package vn.edu.team11.coach.booking.infrastructure;

import java.time.Clock;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.team11.coach.trip.contract.BookingReviewTrips;

@Repository
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class BookingReviewQuery {
    private static final int PAGE_SIZE = 25;
    private static final String BOOKINGS = """
            SELECT b.booking_id AS "bookingId", b.booking_reference AS "reference", b.status,
                   b.trip_id AS "tripId", b.from_stop_id AS "fromStopId", b.to_stop_id AS "toStopId",
                   b.total_amount_vnd AS "totalAmountVnd", b.boarding_time AS "boardingTime",
                   b.alighting_time AS "alightingTime", b.contact_name AS "contactName",
                   b.contact_email AS "contactEmail", b.contact_phone AS "contactPhone",
                   b.hold_created_at AS "createdAt", b.expires_at AS "expiresAt"
            FROM booking b
            """;
    private static final String PAYMENT_STATUS = """
            CASE WHEN a.status = 'Pending' AND (a.result_unknown OR a.expires_at <= :asOf)
                 THEN 'Unknown' ELSE a.status END
            """;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final BookingReviewTrips trips;
    private final Clock clock;

    public BookingReviewQuery(JdbcTemplate jdbc, BookingReviewTrips trips,
                              @Qualifier("bookingClock") Clock clock) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.trips = trips;
        this.clock = clock;
    }

    public Page list(Filter filter) {
        var conditions = new ArrayList<String>();
        var args = new MapSqlParameterSource().addValue("limit", PAGE_SIZE + 1)
                .addValue("offset", ((long) filter.page()) * PAGE_SIZE);
        if (filter.reference() != null) {
            conditions.add("upper(b.booking_reference) = upper(:reference)");
            args.addValue("reference", filter.reference());
        }
        if (filter.tripId() != null) {
            conditions.add("b.trip_id = :tripId");
            args.addValue("tripId", filter.tripId());
        }
        if (filter.routeId() != null) {
            var ids = trips.onRoute(filter.routeId());
            if (ids.isEmpty()) return new Page(List.of(), false);
            conditions.add("b.trip_id IN (:routeTrips)");
            args.addValue("routeTrips", ids);
        }
        if (filter.travelDate() != null) {
            var stops = trips.boardingOn(filter.travelDate());
            String snapshotDate = "(b.boarding_time AT TIME ZONE 'Asia/Ho_Chi_Minh')::date = :travelDate";
            args.addValue("travelDate", filter.travelDate());
            if (stops.isEmpty()) {
                conditions.add(snapshotDate);
            } else {
                conditions.add("(" + snapshotDate + """
                         OR (b.boarding_time IS NULL AND (b.trip_id, b.from_stop_id) IN (:boardingStops)))
                        """);
                args.addValue("boardingStops", stops.stream().map(s -> new Object[]{s.tripId(), s.stopId()}).toList());
            }
        }
        if (filter.bookingStatus() != null) {
            conditions.add("b.status = :bookingStatus");
            args.addValue("bookingStatus", filter.bookingStatus());
        }
        if (filter.paymentStatus() != null) {
            conditions.add("""
                    EXISTS (SELECT 1 FROM payment_attempt a WHERE a.booking_id = b.booking_id
                        AND (%s) = :paymentStatus)
                    """.formatted(PAYMENT_STATUS));
            args.addValue("paymentStatus", filter.paymentStatus()).addValue("asOf", asOf());
        }
        String where = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
        var rows = named.queryForList(BOOKINGS + where + " ORDER BY b.hold_created_at DESC, b.booking_id LIMIT :limit OFFSET :offset", args);
        boolean hasNext = rows.size() > PAGE_SIZE;
        var page = rows.subList(0, Math.min(rows.size(), PAGE_SIZE));
        addJourney(page);
        return new Page(page, hasNext);
    }

    public Optional<Detail> detail(UUID id) {
        var rows = jdbc.queryForList(BOOKINGS + " WHERE b.booking_id = ?", id);
        if (rows.isEmpty()) return Optional.empty();
        addJourney(rows);
        var seats = jdbc.queryForList("""
                SELECT s.physical_seat_id AS "physicalSeatId", s.seat_label AS "seatLabel",
                       s.traveller_name AS "travellerName", s.fare_amount_vnd AS "fareAmountVnd",
                       t.ticket_code AS "ticketCode", t.status AS "ticketStatus"
                FROM booking_seat s LEFT JOIN ticket t USING (booking_seat_id)
                WHERE s.booking_id = ? ORDER BY s.booking_seat_id
                """, id);
        var payments = named.queryForList("""
                SELECT a.reference, %s AS status, a.amount_vnd AS "attemptAmountVnd", a.ordinal,
                       t.transaction_id AS "transactionId", t.amount_vnd AS "verifiedAmountVnd",
                       t.paid_at AS "paidAt", t.verified_at AS "verifiedAt"
                FROM payment_attempt a LEFT JOIN payment_transaction t USING (attempt_id)
                WHERE a.booking_id = :bookingId ORDER BY a.ordinal, t.verified_at, t.transaction_id
                """.formatted(PAYMENT_STATUS), Map.of("bookingId", id, "asOf", asOf()));
        var reconciliation = jdbc.queryForList("""
                SELECT a.reference, c.reason, c.status, c.affected_amount_vnd AS "affectedAmountVnd",
                       c.source_transaction_id AS "transactionId"
                FROM reconciliation_case c JOIN payment_attempt a USING (attempt_id)
                WHERE a.booking_id = ? ORDER BY c.created_at, c.reconciliation_id
                """, id);
        var refunds = jdbc.queryForList("""
                SELECT reason, status, requested_amount_vnd AS "requestedAmountVnd",
                       CASE WHEN status = 'Completed' THEN requested_amount_vnd ELSE 0 END AS "completedAmountVnd",
                       source_transaction_id AS "transactionId"
                FROM refund_request WHERE booking_id = ? ORDER BY created_at, refund_id
                """, id);
        return Optional.of(new Detail(rows.getFirst(), seats, payments, reconciliation, refunds));
    }

    private OffsetDateTime asOf() {
        return clock.instant().atOffset(ZoneOffset.UTC);
    }

    private void addJourney(List<Map<String, Object>> rows) {
        var journeys = trips.describe(rows.stream().map(row -> (UUID) row.get("tripId")).distinct().toList());
        for (var row : rows) {
            var journey = journeys.get(row.get("tripId"));
            if (journey == null) continue;
            row.put("routeName", journey.routeName());
            row.put("fromStopName", journey.stopNames().get(row.get("fromStopId")));
            row.put("toStopName", journey.stopNames().get(row.get("toStopId")));
        }
    }

    public record Filter(String reference, UUID routeId, UUID tripId, LocalDate travelDate,
                         String bookingStatus, String paymentStatus, int page) { }
    public record Page(List<Map<String, Object>> items, boolean hasNext) { }
    public record Detail(Map<String, Object> booking, List<Map<String, Object>> seats,
                         List<Map<String, Object>> payments, List<Map<String, Object>> reconciliation,
                         List<Map<String, Object>> refunds) { }
}
