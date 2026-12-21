package vn.edu.team11.coach.booking.application;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.contract.BookingQueryPort;
import vn.edu.team11.coach.booking.contract.BookingReadException;
import vn.edu.team11.coach.booking.infrastructure.BookingRepository;
import vn.edu.team11.coach.booking.infrastructure.PaymentRepository;

@Service
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class BookingHistoryService {
    private static final ZoneId LOCAL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private final BookingRepository bookings;
    private final PaymentRepository payments;
    private final ObjectProvider<BookingInputs.HistoryTrips> trips;
    private final Clock clock;

    public BookingHistoryService(BookingRepository bookings, PaymentRepository payments,
            ObjectProvider<BookingInputs.HistoryTrips> trips, @Qualifier("bookingClock") Clock clock) {
        this.bookings = bookings;
        this.payments = payments;
        this.trips = trips;
        this.clock = clock;
    }

    public record Summary(UUID bookingId, String bookingReference, String bookingStatus, UUID tripId,
            BookingInputs.Journey journey, OffsetDateTime boardingTime, OffsetDateTime alightingTime,
            int seatCount, long totalAmountVnd, Instant createdAt, Instant expiresAt, String paymentStatus,
            List<String> refundStatuses, List<String> reconciliationStatuses) {}
    public record Ticket(String ticketCode, String status, Instant issuedAt, Instant checkedInAt) {}
    public record Seat(UUID physicalSeatId, String label, String travellerName, long fareAmountVnd, Ticket ticket) {}
    public record Detail(Summary booking, String contactPhone, List<Seat> seats, List<PaymentRepository.Refund> refunds,
            List<PaymentRepository.Review> reconciliation, Instant serverTime) {}
    public record Page(List<Summary> items, int page, int size, long totalItems, Instant serverTime) {}

    public Page list(BookingQueryPort.Requester requester, int page, int size) {
        return list(requester, page, size, "");
    }

    public Page list(BookingQueryPort.Requester requester, int page, int size, String status) {
        UUID account = passenger(requester);
        if (page < 0 || size < 1 || size > 100) throw new BookingReadException("INVALID_REQUEST");
        return read(() -> {
            Instant asOf = now();
            long count = bookings.historyCount(account, status, asOf);
            var rows = bookings.history(account, page, size, status, asOf);
            var details = details(rows, asOf);
            return new Page(details.stream().map(Detail::booking).toList(), page, size, count, asOf);
        });
    }

    public Detail detail(BookingQueryPort.Requester requester, UUID id) {
        UUID account = passenger(requester);
        return read(() -> detail(bookings.owned(account, id), now()));
    }

    public BookingQueryPort.OwnedBookingFacts facts(String reference, BookingQueryPort.Requester requester) {
        UUID account = passenger(requester);
        if (reference == null || !reference.matches("[A-Za-z0-9-]{1,64}"))
            throw new BookingReadException("INVALID_REQUEST");
        return read(() -> {
            var detail = detail(bookings.owned(account, reference), now());
            var b = detail.booking();
            return new BookingQueryPort.OwnedBookingFacts(b.bookingReference(), b.journey(), b.boardingTime(),
                    b.alightingTime(), b.bookingStatus(), b.paymentStatus(), b.refundStatuses(), b.reconciliationStatuses(),
                    detail.seats().stream().map(s -> new BookingQueryPort.SeatFacts(s.label(),
                            s.ticket() == null ? null : s.ticket().status())).toList());
        });
    }

    private Detail detail(BookingRepository.HistoryBooking row, Instant asOf) {
        if (row == null) throw new BookingReadException("BOOKING_INACCESSIBLE");
        return details(List.of(row), asOf).getFirst();
    }

    private List<Detail> details(List<BookingRepository.HistoryBooking> rows, Instant asOf) {
        if (rows.isEmpty()) return List.of();
        var keys = rows.stream().map(b -> new BookingInputs.JourneyKey(b.tripId(), b.fromStopId(), b.toStopId())).distinct().toList();
        var port = trips.getIfAvailable();
        if (port == null) throw unavailable();
        Map<BookingInputs.JourneyKey, BookingInputs.Journey> journeys;
        try { journeys = port.getHistoryFacts(keys); }
        catch (RuntimeException failure) { throw new BookingReadException("BOOKING_HISTORY_UNAVAILABLE", failure); }
        if (journeys == null) throw unavailable();
        var ids = rows.stream().map(BookingRepository.HistoryBooking::id).toList();
        var seats = bookings.historySeats(ids).stream().collect(Collectors.groupingBy(BookingRepository.HistorySeat::bookingId));
        var summaries = payments.summaries(ids, asOf);
        var refunds = payments.historyRefunds(ids);
        var reviews = payments.historyReviews(ids);
        return rows.stream().map(b -> {
            var key = new BookingInputs.JourneyKey(b.tripId(), b.fromStopId(), b.toStopId());
            var journey = journeys.get(key);
            var selected = seats.getOrDefault(b.id(), List.of());
            if (journey == null || !key.equals(journey.key()) || blank(journey.routeName())
                    || blank(journey.fromStopName()) || blank(journey.toStopName()) || blank(b.reference())
                    || b.boardingTime() == null || b.alightingTime() == null || !b.boardingTime().isBefore(b.alightingTime())
                    || selected.isEmpty() || selected.size() > 6 || !summaries.containsKey(b.id())) throw unavailable();
            long total = 0;
            for (var s : selected) {
                if (blank(s.label()) || blank(s.travellerName()) || s.fareAmountVnd() < 0) throw unavailable();
                total = Math.addExact(total, s.fareAmountVnd());
                if (s.ticketCode() != null && (blank(s.ticketCode()) || s.issuedAt() == null
                        || s.ticketStatus() == null || !List.of("Valid", "CheckedIn", "Cancelled").contains(s.ticketStatus())
                        || ("CheckedIn".equals(s.ticketStatus()) && s.checkedInAt() == null))) throw unavailable();
            }
            if (total != b.amount()) throw unavailable();
            var obligations = refunds.get(b.id());
            var cases = reviews.get(b.id());
            var summary = new Summary(b.id(), b.reference(), b.status(), b.tripId(), journey,
                    b.boardingTime().atZone(LOCAL_ZONE).toOffsetDateTime(), b.alightingTime().atZone(LOCAL_ZONE).toOffsetDateTime(),
                    selected.size(), b.amount(), b.createdAt(), b.expiresAt(), summaries.get(b.id()),
                    statuses(obligations.stream().map(PaymentRepository.Refund::status).toList()),
                    statuses(cases.stream().map(PaymentRepository.Review::status).toList()));
            var views = selected.stream().map(s -> new Seat(s.seatId(), s.label(), s.travellerName(), s.fareAmountVnd(),
                    s.ticketCode() == null ? null : new Ticket(s.ticketCode(), s.ticketStatus(), s.issuedAt(), s.checkedInAt()))).toList();
            return new Detail(summary, b.contactPhone(), views, obligations, cases, asOf);
        }).toList();
    }

    private static List<String> statuses(List<String> values) {
        return values.isEmpty() ? List.of("NotRequired") : values.stream().distinct().toList();
    }
    private static boolean blank(String value) { return value == null || value.isBlank(); }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
    private static BookingReadException unavailable() { return new BookingReadException("BOOKING_HISTORY_UNAVAILABLE"); }
    private static UUID passenger(BookingQueryPort.Requester requester) {
        if (requester == null || requester.accountId() == null) throw new BookingReadException("LOGIN_REQUIRED");
        if (!"PASSENGER".equals(requester.role())) throw new BookingReadException("ACCESS_DENIED");
        return requester.accountId();
    }
    private <T> T read(Supplier<T> action) {
        try { return action.get(); }
        catch (DataAccessException | TransactionException | ArithmeticException failure) {
            throw new BookingReadException("BOOKING_HISTORY_UNAVAILABLE", failure);
        }
    }
}
