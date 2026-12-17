package vn.edu.team11.coach.booking.infrastructure;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Supplier;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;

import vn.edu.team11.coach.booking.application.BookingTickets;
import vn.edu.team11.coach.booking.application.CheckInRecord;
import vn.edu.team11.coach.booking.application.StaffBookingRecord;
import vn.edu.team11.coach.booking.application.StaffLookupKey;
import vn.edu.team11.coach.booking.application.StaffRecordsUnavailableException;
import vn.edu.team11.coach.booking.application.StaffTicketRecords;
import vn.edu.team11.coach.booking.application.TicketSummary;
import vn.edu.team11.coach.booking.domain.BookingStatus;
import vn.edu.team11.coach.booking.domain.CheckInFacts;
import vn.edu.team11.coach.booking.domain.TicketStatus;
import vn.edu.team11.coach.trip.contract.OperationalTripFacts;
import vn.edu.team11.coach.trip.contract.TripOperationsException;
import vn.edu.team11.coach.trip.contract.TripOperationsPort;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;
import vn.edu.team11.coach.trip.contract.TripStatus;

/**
 * PostgreSQL S02/S03 records over the P08 Booking snapshot (V8) and the P09 Ticket/audit tables (V9).
 *
 * <p>Trip status, Stop names and current planned times come only from Trip-owned ports: read flows use
 * {@link TripQueryPort#getOperationalTripFacts} in the caller's read-only REPEATABLE_READ transaction; the
 * check-in write locks Trip through {@link TripOperationsPort#lockTrip}, then Booking and Ticket with
 * {@code FOR UPDATE} (Trip → Booking → Ticket), and re-reads Trip facts after the lock. Payment status
 * reuses the P09 summary so S02 and P06 never disagree. Any Trip port failure is reported as unavailable,
 * never as "not found" or as invented facts.
 */
@Repository
public class PostgresStaffTicketRecords implements StaffTicketRecords {
    private static final String BOOKING_COLUMNS = """
            b.booking_id, b.booking_reference, b.status, b.contact_name, b.contact_phone, b.trip_id,
            b.from_stop_id, b.from_stop_index, b.to_stop_id, b.to_stop_index
            """;
    private static final String FACTS_SELECT = """
            select t.ticket_id, t.ticket_code, t.status as ticket_status, t.trip_id as ticket_trip_id,
                t.checked_in_at, t.checked_in_by_staff_id, s.traveller_name, s.seat_label,
                b.booking_id, b.booking_reference, b.status as booking_status, b.trip_id,
                b.from_stop_id, b.from_stop_index, b.to_stop_id, b.to_stop_index
            from ticket t
            join booking_seat s on s.booking_seat_id = t.booking_seat_id and s.booking_id = t.booking_id
            join booking b on b.booking_id = t.booking_id and b.trip_id = t.trip_id
            """;

    private final JdbcTemplate jdbc;
    private final TripQueryPort tripQueries;
    private final TripOperationsPort tripOperations;
    private final PaymentRepository payments;
    private final Clock clock;

    public PostgresStaffTicketRecords(JdbcTemplate jdbc, TripQueryPort tripQueries, TripOperationsPort tripOperations,
                                      PaymentRepository payments, @Qualifier("bookingClock") Clock clock) {
        this.jdbc = jdbc;
        this.tripQueries = tripQueries;
        this.tripOperations = tripOperations;
        this.payments = payments;
        this.clock = clock;
    }

    @Override
    public List<StaffBookingRecord> lookup(StaffLookupKey key, int limit) {
        Objects.requireNonNull(key, "key");
        if (limit <= 0) {
            return List.of();
        }
        var bookings = jdbc.query("select " + BOOKING_COLUMNS + " from booking b where " + lookupPredicate(key),
                (row, n) -> new BookingRow(row.getObject("booking_id", UUID.class), row.getString("booking_reference"),
                        BookingStatus.valueOf(row.getString("status")), row.getString("contact_name"),
                        row.getString("contact_phone"), row.getObject("trip_id", UUID.class),
                        row.getObject("from_stop_id", UUID.class), row.getInt("from_stop_index"),
                        row.getObject("to_stop_id", UUID.class), row.getInt("to_stop_index")), key.value());
        if (bookings.isEmpty()) {
            return List.of();
        }
        var tripIds = bookings.stream().map(BookingRow::tripId).distinct().toList();
        Map<UUID, OperationalTripFacts> trips = tripFacts(() -> tripQueries.getOperationalTripsFacts(tripIds));
        var bookingIds = bookings.stream().map(BookingRow::bookingId).toList();
        var asOf = now();
        Map<UUID, String> paymentStatuses = payments.summaries(bookingIds, asOf);
        if (!paymentStatuses.keySet().containsAll(bookingIds)) {
            throw new StaffRecordsUnavailableException("Payment summary missing for a looked-up Booking");
        }
        var tickets = ticketsByBooking(bookingIds);
        var records = new ArrayList<StaffBookingRecord>();
        for (var booking : bookings) {
            var trip = trips.get(booking.tripId());
            if (trip == null) {
                throw new StaffRecordsUnavailableException("Trip facts missing for Booking " + booking.bookingId());
            }
            var boarding = stop(trip, booking.fromStopId(), booking.fromIndex());
            var alighting = stop(trip, booking.toStopId(), booking.toIndex());
            if (boarding.plannedDepartureTime() == null) {
                throw new StaffRecordsUnavailableException("Boarding time missing for Trip " + trip.tripId());
            }
            records.add(new StaffBookingRecord(booking.bookingId(), booking.reference(), booking.status(),
                    paymentStatuses.get(booking.bookingId()), booking.contactName(), booking.contactPhone(),
                    booking.tripId(), boarding.stopId(), boarding.stopName(), alighting.stopId(), alighting.stopName(),
                    boarding.plannedDepartureTime(), tickets.getOrDefault(booking.bookingId(), List.of())));
        }
        // Order by the current operational boarding time before applying the limit (decision A).
        records.sort(Comparator.comparing(StaffBookingRecord::plannedBoardingTime)
                .thenComparing(StaffBookingRecord::bookingReference));
        return records.size() > limit ? List.copyOf(records.subList(0, limit)) : List.copyOf(records);
    }

    @Override
    public Optional<CheckInFacts> findForCheckIn(String ticketCode) {
        Objects.requireNonNull(ticketCode, "ticketCode");
        var rows = jdbc.query(FACTS_SELECT + " where upper(t.ticket_code) = upper(?)", FactsRow::map, ticketCode);
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        var row = single(rows);
        var trip = tripFacts(() -> tripQueries.getOperationalTripFacts(row.tripId()));
        return Optional.of(row.toFacts(trip.status(), stopsOf(trip.stops(), s -> new StopView(s.stopId(), s.index(),
                s.stopName(), s.plannedDepartureTime()))));
    }

    @Override
    public Optional<CheckInFacts> lockForCheckIn(String ticketCode) {
        Objects.requireNonNull(ticketCode, "ticketCode");
        var discovered = jdbc.query("select trip_id, booking_id, ticket_id from ticket where upper(ticket_code) = upper(?)",
                (row, n) -> new UUID[] {row.getObject("trip_id", UUID.class), row.getObject("booking_id", UUID.class),
                        row.getObject("ticket_id", UUID.class)}, ticketCode);
        if (discovered.isEmpty()) {
            return Optional.empty();
        }
        var ids = single(discovered);
        UUID tripId = ids[0];
        try {
            tripOperations.lockTrip(tripId);
        } catch (TripOperationsException failure) {
            throw new StaffRecordsUnavailableException("Trip lock unavailable", failure);
        }
        jdbc.queryForObject("select booking_id from booking where booking_id = ? for update", UUID.class, ids[1]);
        jdbc.queryForObject("select ticket_id from ticket where ticket_id = ? for update", UUID.class, ids[2]);
        var row = single(jdbc.query(FACTS_SELECT + " where t.ticket_id = ?", FactsRow::map, ids[2]));
        if (!tripId.equals(row.tripId())) {
            throw new StaffRecordsUnavailableException("Ticket Trip changed while locking");
        }
        try {
            var trip = tripOperations.readExistingBookingTripAfterLock(tripId, now());
            return Optional.of(row.toFacts(trip.status(), stopsOf(trip.stops(), s -> new StopView(s.stopId(), s.index(),
                    s.stopName(), s.plannedDepartureTime()))));
        } catch (TripOperationsException failure) {
            throw new StaffRecordsUnavailableException("Trip facts unavailable after lock", failure);
        }
    }

    @Override
    public Optional<BookingTickets> findBookingTickets(String bookingReference) {
        Objects.requireNonNull(bookingReference, "bookingReference");
        var bookings = jdbc.query("""
                select booking_id, booking_reference, trip_id from booking where upper(booking_reference) = upper(?)
                """, (row, n) -> new BookingTickets(row.getObject("booking_id", UUID.class),
                        row.getString("booking_reference"), row.getObject("trip_id", UUID.class), List.of()),
                bookingReference);
        if (bookings.isEmpty()) {
            return Optional.empty();
        }
        var booking = single(bookings);
        return Optional.of(new BookingTickets(booking.bookingId(), booking.bookingReference(), booking.tripId(),
                ticketsByBooking(List.of(booking.bookingId())).getOrDefault(booking.bookingId(), List.of())));
    }

    @Override
    public boolean markCheckedIn(CheckInRecord record) {
        Objects.requireNonNull(record, "record");
        var at = OffsetDateTime.ofInstant(record.checkedInAt(), ZoneOffset.UTC);
        int updated = jdbc.update("""
                update ticket set status = 'CheckedIn', checked_in_at = ?, checked_in_by_staff_id = ?
                where ticket_id = ? and booking_id = ? and trip_id = ? and status = 'Valid'
                """, at, record.staffAccountId(), record.ticketId(), record.bookingId(), record.tripId());
        if (updated == 0) {
            return false;
        }
        jdbc.update("""
                insert into ticket_check_in_audit (check_in_id, ticket_id, booking_id, trip_id, boarding_stop_id,
                    staff_account_id, checked_in_at)
                values (?, ?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID(), record.ticketId(), record.bookingId(), record.tripId(),
                record.boardingStopId(), record.staffAccountId(), at);
        return true;
    }

    private Map<UUID, List<TicketSummary>> ticketsByBooking(List<UUID> bookingIds) {
        var result = new LinkedHashMap<UUID, List<TicketSummary>>();
        if (bookingIds.isEmpty()) {
            return result;
        }
        String placeholders = String.join(",", Collections.nCopies(bookingIds.size(), "?"));
        jdbc.query("""
                select t.booking_id, t.ticket_code, t.status, s.traveller_name, s.seat_label
                from ticket t join booking_seat s on s.booking_seat_id = t.booking_seat_id and s.booking_id = t.booking_id
                where t.booking_id in (%s)
                order by t.booking_id, s.seat_label, t.ticket_code
                """.formatted(placeholders), (RowCallbackHandler) row -> {
            String seat = row.getString("seat_label");
            if (seat == null) {
                throw new StaffRecordsUnavailableException("Seat label missing for Ticket " + row.getString("ticket_code"));
            }
            result.computeIfAbsent(row.getObject("booking_id", UUID.class), id -> new ArrayList<>())
                    .add(new TicketSummary(row.getString("ticket_code"), row.getString("traveller_name"), seat,
                            TicketStatus.valueOf(row.getString("status"))));
        }, bookingIds.toArray());
        result.replaceAll((id, list) -> List.copyOf(list));
        return result;
    }

    private static String lookupPredicate(StaffLookupKey key) {
        return switch (key.kind()) {
            case BOOKING_REFERENCE -> "upper(b.booking_reference) = upper(?)";
            case TICKET_CODE -> "b.booking_id in (select booking_id from ticket where upper(ticket_code) = upper(?))";
            // Separators are removed on both sides; no 0 ↔ +84 rewriting (CTMS-9, 05/12/2026).
            case CONTACT_PHONE -> "regexp_replace(b.contact_phone, '[[:space:].-]', '', 'g') = ?";
        };
    }

    private static OperationalTripFacts.Stop stop(OperationalTripFacts trip, UUID stopId, int index) {
        return trip.stops().stream().filter(s -> s.stopId().equals(stopId) && s.index() == index).findFirst()
                .orElseThrow(() -> new StaffRecordsUnavailableException("Booking Stop not on Trip " + trip.tripId()));
    }

    private static <S> Map<UUID, StopView> stopsOf(List<S> stops, Function<S, StopView> view) {
        var map = new LinkedHashMap<UUID, StopView>();
        stops.forEach(s -> {
            var v = view.apply(s);
            map.put(v.stopId(), v);
        });
        return map;
    }

    private static <T> T single(List<T> rows) {
        if (rows.size() != 1) {
            throw new StaffRecordsUnavailableException("Expected one record but found " + rows.size());
        }
        return rows.getFirst();
    }

    private static <T> T tripFacts(Supplier<T> read) {
        try {
            var facts = read.get();
            if (facts == null) {
                throw new StaffRecordsUnavailableException("Trip facts unavailable");
            }
            return facts;
        } catch (TripQueryException failure) {
            throw new StaffRecordsUnavailableException("Trip facts unavailable: " + failure.getCode(), failure);
        }
    }

    private Instant now() {
        return clock.instant().truncatedTo(ChronoUnit.MICROS);
    }

    private record BookingRow(UUID bookingId, String reference, BookingStatus status, String contactName,
                              String contactPhone, UUID tripId, UUID fromStopId, int fromIndex, UUID toStopId,
                              int toIndex) {
    }

    private record StopView(UUID stopId, int index, String name, Instant plannedDepartureTime) {
    }

    private record FactsRow(UUID ticketId, String ticketCode, TicketStatus ticketStatus, UUID ticketTripId,
                            Instant checkedInAt, UUID checkedInBy, String travellerName, String seatLabel,
                            UUID bookingId, String bookingReference, BookingStatus bookingStatus, UUID tripId,
                            UUID fromStopId, int fromIndex, UUID toStopId, int toIndex) {
        static FactsRow map(java.sql.ResultSet row, int n) throws java.sql.SQLException {
            var checkedIn = row.getObject("checked_in_at", OffsetDateTime.class);
            return new FactsRow(row.getObject("ticket_id", UUID.class), row.getString("ticket_code"),
                    TicketStatus.valueOf(row.getString("ticket_status")), row.getObject("ticket_trip_id", UUID.class),
                    checkedIn == null ? null : checkedIn.toInstant(), row.getObject("checked_in_by_staff_id", UUID.class),
                    row.getString("traveller_name"), row.getString("seat_label"),
                    row.getObject("booking_id", UUID.class), row.getString("booking_reference"),
                    BookingStatus.valueOf(row.getString("booking_status")), row.getObject("trip_id", UUID.class),
                    row.getObject("from_stop_id", UUID.class), row.getInt("from_stop_index"),
                    row.getObject("to_stop_id", UUID.class), row.getInt("to_stop_index"));
        }

        CheckInFacts toFacts(TripStatus tripStatus, Map<UUID, StopView> stops) {
            var boarding = stops.get(fromStopId);
            var alighting = stops.get(toStopId);
            if (boarding == null || alighting == null || boarding.index() != fromIndex || alighting.index() != toIndex
                    || boarding.plannedDepartureTime() == null || seatLabel == null) {
                throw new StaffRecordsUnavailableException("Ticket " + ticketCode + " has unverifiable journey facts");
            }
            return new CheckInFacts(ticketId, ticketCode, ticketStatus, bookingId, bookingReference, bookingStatus,
                    tripId, tripStatus, fromStopId, fromIndex, boarding.name(), toStopId, alighting.name(),
                    boarding.plannedDepartureTime(), travellerName, seatLabel, checkedInAt, checkedInBy);
        }
    }
}
