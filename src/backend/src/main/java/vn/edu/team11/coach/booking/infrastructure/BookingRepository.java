package vn.edu.team11.coach.booking.infrastructure;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.domain.BookingSelection;
import vn.edu.team11.coach.booking.domain.BookingStatus;
import vn.edu.team11.coach.booking.domain.SeatAllocation;
import vn.edu.team11.coach.booking.domain.Segment;
import vn.edu.team11.coach.trip.contract.LayoutSeat;

@Repository
public class BookingRepository {
    private final JdbcTemplate jdbc;

    public BookingRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record HistoryBooking(UUID id, UUID tripId, UUID fromStopId, UUID toStopId, String reference,
            String status, long amount, Instant createdAt, Instant expiresAt, Instant boardingTime, Instant alightingTime, String contactPhone) {}
    public record HistorySeat(UUID bookingId, UUID seatId, String label, String travellerName, long fareAmountVnd,
            String ticketCode, String ticketStatus, Instant issuedAt, Instant checkedInAt) {}

    private static final String HISTORY_FILTER = """
            passenger_account_id = ? and case ?::text
                when '' then true
                when 'Pending' then status = 'Pending' and expires_at > ?
                when 'Confirmed' then status = 'Confirmed'
                when 'Closed' then status in ('Cancelled', 'Expired') or (status = 'Pending' and expires_at <= ?)
                else false
            end
            """;

    public long historyCount(UUID passenger, String status, Instant asOf) {
        var cutoff = asOf.atOffset(java.time.ZoneOffset.UTC);
        return jdbc.queryForObject("select count(*) from booking where " + HISTORY_FILTER,
                Long.class, passenger, status, cutoff, cutoff);
    }

    public List<HistoryBooking> history(UUID passenger, int page, int size, String status, Instant asOf) {
        var cutoff = asOf.atOffset(java.time.ZoneOffset.UTC);
        return jdbc.query("select * from booking where " + HISTORY_FILTER
                + " order by hold_created_at desc, booking_id desc limit ? offset ?",
                (r,n) -> historyRow(r), passenger, status, cutoff, cutoff, size, (long) page * size);
    }

    public HistoryBooking owned(UUID passenger, UUID id) {
        return jdbc.query("select * from booking where passenger_account_id=? and booking_id=?",
                (r,n) -> historyRow(r), passenger, id).stream().findFirst().orElse(null);
    }

    public HistoryBooking owned(UUID passenger, String reference) {
        return jdbc.query("select * from booking where passenger_account_id=? and upper(booking_reference)=upper(?)",
                (r,n) -> historyRow(r), passenger, reference).stream().findFirst().orElse(null);
    }

    public List<HistorySeat> historySeats(List<UUID> ids) {
        if (ids.isEmpty()) return List.of();
        String placeholders = String.join(",", java.util.Collections.nCopies(ids.size(), "?"));
        return jdbc.query("""
                select s.*, t.ticket_code, t.status as ticket_status, t.issued_at, t.checked_in_at
                from booking_seat s left join ticket t on t.booking_seat_id=s.booking_seat_id
                where s.booking_id in (%s) order by s.booking_id, s.booking_seat_id
                """.formatted(placeholders), (r,n) -> new HistorySeat(r.getObject("booking_id", UUID.class),
                r.getObject("physical_seat_id", UUID.class), r.getString("seat_label"), r.getString("traveller_name"),
                r.getLong("fare_amount_vnd"), r.getString("ticket_code"), r.getString("ticket_status"),
                historyTime(r, "issued_at"), historyTime(r, "checked_in_at")), ids.toArray());
    }

    private static HistoryBooking historyRow(java.sql.ResultSet r) throws java.sql.SQLException {
        return new HistoryBooking(r.getObject("booking_id", UUID.class), r.getObject("trip_id", UUID.class),
                r.getObject("from_stop_id", UUID.class), r.getObject("to_stop_id", UUID.class), r.getString("booking_reference"),
                r.getString("status"), r.getLong("total_amount_vnd"), historyTime(r, "hold_created_at"),
                historyTime(r, "expires_at"), historyTime(r, "boarding_time"), historyTime(r, "alighting_time"), r.getString("contact_phone"));
    }

    private static Instant historyTime(java.sql.ResultSet r, String column) throws java.sql.SQLException {
        OffsetDateTime value = r.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    public StoredCreation findCreation(UUID passengerId, UUID key) {
        return jdbc.query("""
                select booking_id, booking_reference, status, total_amount_vnd, expires_at, creation_payload_hash
                from booking where passenger_account_id = ? and creation_request_key = ?
                """, (row, index) -> new StoredCreation(row.getObject("booking_id", UUID.class),
                row.getString("booking_reference"), BookingStatus.valueOf(row.getString("status")),
                row.getLong("total_amount_vnd"), row.getObject("expires_at", OffsetDateTime.class).toInstant(),
                row.getString("creation_payload_hash")), passengerId, key).stream().findFirst().orElse(null);
    }

    public boolean insertPending(PendingBooking booking) {
        var selection = booking.selection();
        var facts = booking.facts();
        var verified = facts.seatFacts();
        var contact = booking.contact();
        var created = booking.createdAt().atOffset(ZoneOffset.UTC);
        var expiry = booking.expiresAt().atOffset(ZoneOffset.UTC);
        int inserted = jdbc.update("""
                insert into booking (booking_id, passenger_account_id, trip_id, from_stop_id, to_stop_id,
                    from_stop_index, to_stop_index, status, total_amount_vnd, hold_created_at, expires_at,
                    booking_reference, contact_name, contact_email, contact_phone, boarding_time, alighting_time,
                    creation_request_key, creation_payload_hash)
                values (?, ?, ?, ?, ?, ?, ?, 'Pending', ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                on conflict (passenger_account_id, creation_request_key) do nothing
                """, booking.id(), booking.passengerId(), selection.tripId(), selection.fromStopId(),
                selection.toStopId(), verified.fromStopIndex(), verified.toStopIndex(),
                Math.multiplyExact(facts.fareAmountVndPerSeat(), selection.seats().size()), created, expiry,
                reference(booking.id()), contact.fullName(), contact.email(), contact.phone(),
                facts.boardingTime().atOffset(ZoneOffset.UTC), facts.alightingTime().atOffset(ZoneOffset.UTC),
                booking.key(), booking.payloadHash());
        if (inserted == 0) {
            return false;
        }
        var labels = verified.seatLayout().seats().stream().collect(Collectors.toMap(
                LayoutSeat::physicalSeatId, LayoutSeat::label));
        for (var seat : selection.seats()) {
            UUID bookingSeatId = UUID.randomUUID();
            jdbc.update("""
                    insert into booking_seat (booking_seat_id, booking_id, physical_seat_id,
                        traveller_name, fare_amount_vnd, seat_label) values (?, ?, ?, ?, ?, ?)
                    """, bookingSeatId, booking.id(), seat.physicalSeatId(), seat.travellerName(),
                    facts.fareAmountVndPerSeat(), labels.get(seat.physicalSeatId()));
            jdbc.update("""
                    insert into seat_allocation (seat_allocation_id, booking_seat_id, booking_id, trip_id,
                        physical_seat_id, from_stop_index, to_stop_index, kind, expires_at)
                    values (?, ?, ?, ?, ?, ?, ?, 'Hold', ?)
                    """, UUID.randomUUID(), bookingSeatId, booking.id(), selection.tripId(), seat.physicalSeatId(),
                    verified.fromStopIndex(), verified.toStopIndex(), expiry);
        }
        return true;
    }

    public static String reference(UUID id) {
        return "BK-" + id.toString().replace("-", "").toUpperCase(Locale.ROOT);
    }

    public record StoredCreation(UUID bookingId, String bookingReference, BookingStatus status,
                                 long totalAmountVnd, Instant expiresAt, String payloadHash) {}

    public record PendingBooking(UUID id, UUID passengerId, UUID key, String payloadHash, BookingSelection selection,
                                 BookingInputs.TripFacts facts, BookingInputs.Contact contact,
                                 Instant createdAt, Instant expiresAt) {}

    public record CancellationBooking(UUID id, UUID passenger, UUID trip, UUID boardingStop, String reference,
                                      BookingStatus status, long amount, Instant expiresAt, Instant boardingTime,
                                      UUID fulfilledBy) {}
    public record CancellationSeat(UUID bookingSeatId, UUID physicalSeatId, String label, String travellerName,
                                   long fareAmountVnd, String ticketCode, String ticketStatus) {}
    public record CancellationRecord(UUID cancellationId, String source, Instant cancelledAt, long paidFareAmountVnd,
                                     long refundAmountVnd, long cancellationChargeVnd) {}
    public record CancellationChanges(int tickets, int allocations) {}

    public CancellationBooking cancellationBooking(UUID id, boolean lock) {
        return jdbc.query("select * from booking where booking_id=?" + (lock ? " for update" : ""), (r,n) ->
                new CancellationBooking(r.getObject("booking_id", UUID.class), r.getObject("passenger_account_id", UUID.class),
                        r.getObject("trip_id", UUID.class), r.getObject("from_stop_id", UUID.class), r.getString("booking_reference"),
                        BookingStatus.valueOf(r.getString("status")), r.getLong("total_amount_vnd"),
                        r.getObject("expires_at", OffsetDateTime.class).toInstant(),
                        r.getObject("boarding_time", OffsetDateTime.class) == null ? null : r.getObject("boarding_time", OffsetDateTime.class).toInstant(),
                        r.getObject("fulfilled_by_transaction_id", UUID.class)), id).stream().findFirst().orElse(null);
    }

    public List<CancellationSeat> cancellationSeats(UUID booking) {
        return jdbc.query("""
                select s.*,t.ticket_code,t.status as ticket_status from booking_seat s
                left join ticket t on t.booking_seat_id=s.booking_seat_id where s.booking_id=? order by s.booking_seat_id
                """, (r,n) -> new CancellationSeat(r.getObject("booking_seat_id", UUID.class), r.getObject("physical_seat_id", UUID.class),
                        r.getString("seat_label"), r.getString("traveller_name"), r.getLong("fare_amount_vnd"),
                        r.getString("ticket_code"), r.getString("ticket_status")), booking);
    }

    public void lockCancellationTickets(UUID booking) {
        jdbc.queryForList("""
                select t.ticket_id from ticket t join booking_seat s on s.booking_seat_id=t.booking_seat_id
                where s.booking_id=? order by t.ticket_id for update of t
                """, UUID.class, booking);
    }

    public CancellationRecord cancellation(UUID booking) {
        return jdbc.query("select * from booking_cancellation where booking_id=?", (r,n) ->
                new CancellationRecord(r.getObject("cancellation_id", UUID.class), r.getString("source"),
                        r.getObject("cancelled_at", OffsetDateTime.class).toInstant(), r.getLong("paid_fare_amount_vnd"),
                        r.getLong("refund_amount_vnd"), r.getLong("cancellation_charge_vnd")), booking).stream().findFirst().orElse(null);
    }

    public CancellationChanges cancel(CancellationBooking b, String source, UUID actor, String reason,
                                       long paidFare, long refund, Instant asOf) {
        if (jdbc.update("update booking set status='Cancelled' where booking_id=? and status=?", b.id(), b.status().name()) != 1)
            throw new IllegalStateException("Booking status changed during cancellation");
        int released = jdbc.update("update seat_allocation set released_at=? where booking_id=? and released_at is null",
                asOf.atOffset(ZoneOffset.UTC), b.id());
        int tickets = jdbc.update("""
                update ticket t set status='Cancelled' from booking_seat s
                where s.booking_id=? and s.booking_seat_id=t.booking_seat_id and t.status<>'Cancelled'
                """, b.id());
        jdbc.update("""
                insert into booking_cancellation(cancellation_id,booking_id,source,actor_account_id,reason,cancelled_at,
                    paid_fare_amount_vnd,refund_amount_vnd,cancellation_charge_vnd) values (?,?,?,?,?,?,?,?,?)
                """, UUID.randomUUID(), b.id(), source, actor, reason, asOf.atOffset(ZoneOffset.UTC), paidFare, refund, paidFare-refund);
        return new CancellationChanges(tickets, released);
    }

    public List<UUID> operatorCancellationCandidates(UUID trip) {
        return jdbc.queryForList("select booking_id from booking where trip_id=? and status in ('Pending','Confirmed') order by booking_id for update",
                UUID.class, trip);
    }

    public int expireDueBookings(Instant asOf) {
        OffsetDateTime timestamp = Objects.requireNonNull(asOf, "asOf").atOffset(ZoneOffset.UTC);
        return jdbc.queryForObject("""
                with due as (
                    select booking_id from booking
                    where status = 'Pending' and expires_at <= ?
                    order by booking_id for update skip locked
                ), expired as (
                    update booking b set status = 'Expired' from due
                    where b.booking_id = due.booking_id and b.status = 'Pending' and b.expires_at <= ?
                    returning b.booking_id
                ), released as (
                    update seat_allocation a set released_at = ? from expired
                    where a.booking_id = expired.booking_id and a.kind = 'Hold' and a.released_at is null
                    returning a.seat_allocation_id
                )
                select count(*) from expired
                """, Integer.class, timestamp, timestamp, timestamp);
    }

    public List<SeatAllocation> findCandidates(UUID tripId, Segment segment) {
        Objects.requireNonNull(tripId, "tripId");
        Objects.requireNonNull(segment, "segment");
        return jdbc.query("""
                select a.trip_id, a.physical_seat_id, a.from_stop_index, a.to_stop_index,
                    b.status, a.kind, a.expires_at, a.released_at
                from seat_allocation a join booking b on b.booking_id = a.booking_id
                where a.trip_id = ? and a.from_stop_index < ? and a.to_stop_index > ?
                    and a.released_at is null
                """, (row, rowNumber) -> {
                    OffsetDateTime expiresAt = row.getObject("expires_at", OffsetDateTime.class);
                    OffsetDateTime releasedAt = row.getObject("released_at", OffsetDateTime.class);
                    return new SeatAllocation(row.getObject("trip_id", UUID.class),
                            row.getObject("physical_seat_id", UUID.class),
                            new Segment(row.getInt("from_stop_index"), row.getInt("to_stop_index")),
                            BookingStatus.valueOf(row.getString("status")),
                            SeatAllocation.Kind.valueOf(row.getString("kind")),
                            expiresAt == null ? null : expiresAt.toInstant(),
                            releasedAt == null ? null : releasedAt.toInstant());
                }, tripId, segment.toStopIndex(), segment.fromStopIndex());
    }
}
