package vn.edu.team11.coach.booking.application;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataAccessResourceFailureException;

import vn.edu.team11.coach.booking.domain.BookingStatus;
import vn.edu.team11.coach.booking.domain.CheckInFacts;
import vn.edu.team11.coach.booking.domain.TicketStatus;
import vn.edu.team11.coach.trip.contract.TripStatus;

/**
 * In-memory fixture Tickets for S02/S03 development before P09 issues real Tickets (C1 PA5 section 5).
 * Scheduled Trips 501/502 and Stop IDs reuse the PA5 demo seed (PR #24), where they are Scheduled too.
 * Departed/Cancelled/Completed Trips use fixture-only IDs (prefix 31000000) because the seed has no such
 * Trips; a PostgreSQL fixture must create matching Trips. Booking/Ticket codes are synthetic. It records
 * every write so tests can prove C01 and S02 never mutate records.
 */
public final class StaffTicketFixture implements StaffTicketRecords {
    public static final UUID TRIP_SCHEDULED = id("501");
    public static final UUID TRIP_OTHER = id("502");
    public static final UUID TRIP_DEPARTED = UUID.fromString("31000000-0000-4000-8000-000000000601");
    public static final UUID TRIP_CANCELLED = UUID.fromString("31000000-0000-4000-8000-000000000602");
    public static final UUID TRIP_COMPLETED = UUID.fromString("31000000-0000-4000-8000-000000000603");
    public static final UUID STOP_0 = id("101");
    public static final UUID STOP_1 = id("102");
    public static final UUID STOP_2 = id("103");
    public static final UUID STOP_3 = id("104");
    public static final UUID STAFF_EARLIER = UUID.fromString("5aaaaaaa-0000-4000-8000-000000000002");
    public static final String SHARED_PHONE = "0901234567";
    public static final Instant EARLIER_CHECK_IN = Instant.parse("2026-12-01T22:40:00Z");

    private final Map<String, Booking> bookings = new LinkedHashMap<>();
    private final Map<String, CheckInFacts> tickets = new LinkedHashMap<>();
    private final List<CheckInRecord> audits = new ArrayList<>();
    private int writeAttempts;
    private boolean failReads;
    private boolean failWrites;
    private boolean refuseWrites;

    public StaffTicketFixture() {
        reset();
    }

    /** Restores the original fixture records and clears failure switches and audits. */
    public synchronized void reset() {
        bookings.clear();
        tickets.clear();
        audits.clear();
        writeAttempts = 0;
        failReads = false;
        failWrites = false;
        refuseWrites = false;
        booking("BK-PA5A01", BookingStatus.Confirmed, "Succeeded", "Nguyễn Văn An", SHARED_PHONE,
                TRIP_SCHEDULED, TripStatus.Scheduled, 1, "2026-12-02T01:00:00Z",
                ticket("TK-VALID-0001", TicketStatus.Valid, "Nguyễn Văn An", "S07"),
                ticket("TK-VALID-0002", TicketStatus.Valid, "Trần Thị Bình", "S08"));
        booking("BK-PA5A02", BookingStatus.Confirmed, "Succeeded", "Lê Văn Cường", "090 123 4567",
                TRIP_SCHEDULED, TripStatus.Scheduled, 0, "2026-12-01T23:00:00Z",
                ticket("TK-CHECKED-0001", TicketStatus.CheckedIn, "Lê Văn Cường", "S01"));
        booking("BK-PA5A03", BookingStatus.Cancelled, "Succeeded", "Phạm Thị Dung", "0912000003",
                TRIP_SCHEDULED, TripStatus.Scheduled, 0, "2026-12-01T23:00:00Z",
                ticket("TK-CANCEL-0001", TicketStatus.Cancelled, "Phạm Thị Dung", "S02"));
        booking("BK-PA5A04", BookingStatus.Pending, "Succeeded", "Hoàng Văn Em", "0912000004",
                TRIP_SCHEDULED, TripStatus.Scheduled, 0, "2026-12-01T23:00:00Z",
                ticket("TK-PENDING-0001", TicketStatus.Valid, "Hoàng Văn Em", "S03"));
        booking("BK-PA5A05", BookingStatus.Pending, null, "Võ Thị Giang", "0912000005",
                TRIP_SCHEDULED, TripStatus.Scheduled, 0, "2026-12-01T23:00:00Z");
        booking("BK-PA5B01", BookingStatus.Confirmed, "Succeeded", "Đặng Văn Hải", "0912000006",
                TRIP_OTHER, TripStatus.Scheduled, 1, "2026-12-02T04:00:00Z",
                ticket("TK-OTHER-0001", TicketStatus.Valid, "Đặng Văn Hải", "S11"));
        booking("BK-PA5C01", BookingStatus.Confirmed, "Succeeded", "Bùi Thị Hoa", "0912000007",
                TRIP_DEPARTED, TripStatus.Departed, 0, "2026-12-02T06:00:00Z",
                ticket("TK-DEP-FIRST-01", TicketStatus.Valid, "Bùi Thị Hoa", "S05"));
        booking("BK-PA5C02", BookingStatus.Confirmed, "Succeeded", "Ngô Văn Khoa", "0912000008",
                TRIP_DEPARTED, TripStatus.Departed, 2, "2026-12-02T09:25:00Z",
                ticket("TK-DEP-MID-01", TicketStatus.Valid, "Ngô Văn Khoa", "S06"));
        booking("BK-PA5D01", BookingStatus.Confirmed, "Succeeded", "Đỗ Thị Lan", "0912000009",
                TRIP_CANCELLED, TripStatus.Cancelled, 1, "2026-12-02T17:30:00Z",
                ticket("TK-TRIPCXL-01", TicketStatus.Valid, "Đỗ Thị Lan", "L01"));
        booking("BK-PA5E01", BookingStatus.Confirmed, "Succeeded", "Trịnh Văn Minh", "0912000010",
                TRIP_COMPLETED, TripStatus.Completed, 1, "2026-11-30T01:00:00Z",
                ticket("TK-COMPLETED-01", TicketStatus.Valid, "Trịnh Văn Minh", "S09"));
    }

    @Override
    public List<StaffBookingRecord> lookup(StaffLookupKey key, int limit) {
        failIfReadsBroken();
        var matches = bookings.values().stream().filter(booking -> switch (key.kind()) {
            case BOOKING_REFERENCE -> booking.reference.equalsIgnoreCase(key.value());
            case TICKET_CODE -> booking.ticketCodes.stream().anyMatch(code -> code.equalsIgnoreCase(key.value()));
            case CONTACT_PHONE -> digits(booking.phone).equals(digits(key.value()));
        }).map(this::record).sorted(Comparator.comparing(StaffBookingRecord::bookingReference).reversed()).toList();
        return matches.size() > limit ? matches.subList(0, limit) : matches;
    }

    @Override
    public Optional<CheckInFacts> findForCheckIn(String ticketCode) {
        failIfReadsBroken();
        return Optional.ofNullable(tickets.get(ticketCode.toUpperCase()));
    }

    @Override
    public synchronized Optional<CheckInFacts> lockForCheckIn(String ticketCode) {
        return findForCheckIn(ticketCode);
    }

    @Override
    public Optional<BookingTickets> findBookingTickets(String bookingReference) {
        failIfReadsBroken();
        var booking = bookings.get(bookingReference.toUpperCase());
        return Optional.ofNullable(booking).map(found -> new BookingTickets(found.id, found.reference, found.tripId,
                summaries(found)));
    }

    @Override
    public synchronized boolean markCheckedIn(CheckInRecord record) {
        writeAttempts++;
        if (failWrites) {
            throw new DataAccessResourceFailureException("fixture write failure");
        }
        var entry = tickets.entrySet().stream().filter(e -> e.getValue().ticketId().equals(record.ticketId()))
                .findFirst().orElseThrow();
        var current = entry.getValue();
        if (refuseWrites || current.ticketStatus() != TicketStatus.Valid) {
            return false;
        }
        entry.setValue(withStatus(current, TicketStatus.CheckedIn, record.checkedInAt(), record.staffAccountId()));
        audits.add(record);
        return true;
    }

    public CheckInFacts ticket(String code) {
        return tickets.get(code);
    }

    public List<CheckInRecord> audits() {
        return List.copyOf(audits);
    }

    public int writeAttempts() {
        return writeAttempts;
    }

    public void failReads() {
        failReads = true;
    }

    public void failWrites() {
        failWrites = true;
    }

    /** Simulates the conditional UPDATE matching no row although the lock was taken. */
    public void refuseWrites() {
        refuseWrites = true;
    }

    /** Simulates P10/S04 cancelling a Ticket between Staff review and save. */
    public void cancelTicket(String code) {
        var current = tickets.get(code);
        tickets.put(code, withStatus(current, TicketStatus.Cancelled, current.checkedInAt(),
                current.checkedInByStaffId()));
    }

    private void failIfReadsBroken() {
        if (failReads) {
            throw new DataAccessResourceFailureException("fixture read failure");
        }
    }

    private StaffBookingRecord record(Booking booking) {
        return new StaffBookingRecord(booking.id, booking.reference, booking.status, booking.paymentStatus,
                booking.contactName, booking.phone, booking.tripId, booking.boardingStopId,
                stopName(booking.boardingStopId), STOP_3, stopName(STOP_3), booking.boardingTime, summaries(booking));
    }

    private List<TicketSummary> summaries(Booking booking) {
        return booking.ticketCodes.stream().map(tickets::get).map(facts -> new TicketSummary(facts.ticketCode(),
                facts.travellerName(), facts.seatCode(), facts.ticketStatus())).toList();
    }

    private void booking(String reference, BookingStatus status, String paymentStatus, String contactName,
                         String phone, UUID tripId, TripStatus tripStatus, int boardingIndex, String boardingTime,
                         TicketSeed... seeds) {
        var bookingId = UUID.nameUUIDFromBytes(reference.getBytes());
        var boardingStop = List.of(STOP_0, STOP_1, STOP_2).get(boardingIndex);
        var booking = new Booking(bookingId, reference, status, paymentStatus, contactName, phone, tripId,
                boardingStop, Instant.parse(boardingTime), new ArrayList<>());
        for (var seed : seeds) {
            boolean checkedIn = seed.status == TicketStatus.CheckedIn;
            tickets.put(seed.code, new CheckInFacts(UUID.nameUUIDFromBytes(seed.code.getBytes()), seed.code,
                    seed.status, bookingId, reference, status, tripId, tripStatus, boardingStop, boardingIndex,
                    stopName(boardingStop), STOP_3, stopName(STOP_3), booking.boardingTime, seed.traveller,
                    seed.seat, checkedIn ? EARLIER_CHECK_IN : null, checkedIn ? STAFF_EARLIER : null));
            booking.ticketCodes.add(seed.code);
        }
        bookings.put(reference, booking);
    }

    private static CheckInFacts withStatus(CheckInFacts f, TicketStatus status, Instant at, UUID staff) {
        return new CheckInFacts(f.ticketId(), f.ticketCode(), status, f.bookingId(), f.bookingReference(),
                f.bookingStatus(), f.tripId(), f.tripStatus(), f.boardingStopId(), f.boardingStopIndex(),
                f.boardingStopName(), f.alightingStopId(), f.alightingStopName(), f.plannedBoardingTime(),
                f.travellerName(), f.seatCode(), at, staff);
    }

    private static TicketSeed ticket(String code, TicketStatus status, String traveller, String seat) {
        return new TicketSeed(code, status, traveller, seat);
    }

    private static String stopName(UUID stop) {
        return Map.of(STOP_0, "Bến xe Nước Ngầm", STOP_1, "Bến xe Phủ Lý", STOP_2, "Bến xe trung tâm Ninh Bình",
                STOP_3, "Bến xe Bắc Vinh").get(stop);
    }

    private static String digits(String phone) {
        return phone.replaceAll("[^0-9+]", "");
    }

    private static UUID id(String suffix) {
        return UUID.fromString("21000000-0000-4000-8000-000000000" + suffix);
    }

    private record TicketSeed(String code, TicketStatus status, String traveller, String seat) {
    }

    private record Booking(UUID id, String reference, BookingStatus status, String paymentStatus, String contactName,
                           String phone, UUID tripId, UUID boardingStopId, Instant boardingTime,
                           List<String> ticketCodes) {
    }
}
