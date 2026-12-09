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
