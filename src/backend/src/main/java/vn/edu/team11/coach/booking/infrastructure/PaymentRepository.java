package vn.edu.team11.coach.booking.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.stereotype.Repository;

@Repository
public class PaymentRepository {
    private final JdbcTemplate jdbc;

    public PaymentRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    public record Booking(UUID id, UUID passenger, UUID trip, String status, long amount, Instant expiry,
                          int fromIndex, int toIndex) {}
    public record Attempt(UUID id, UUID booking, UUID passenger, UUID key, String reference, int ordinal,
                          long amount, String status, Instant createdAt, Instant expiresAt, String ip,
                          int queryCount, boolean reviewRequired) {}
    public record Inbox(UUID id, UUID attempt, String json, Instant processedAt) {}
    public record QueryClaim(Attempt attempt, UUID token) {}
    public record InboxClaim(UUID id, UUID token, int retryCount) {}
    public record Transaction(UUID id, UUID attempt, long amount) {}
    public record Ticket(UUID ticketId, String ticketCode, UUID bookingSeatId, String status) {}
    public record Review(String reason, String status, Long affectedAmountVnd) {}
    public record Refund(UUID refundId, long requestedAmountVnd, String status, String processing, Instant verifiedAt) {}
    public record RefundDispatch(UUID id, String reference, String originalTransactionNo, long amount, Instant checkoutCreatedAt) {}

    public Booking booking(UUID id, boolean lock) {
        return jdbc.query("select * from booking where booking_id = ?" + (lock ? " for update" : ""),
                (r, n) -> new Booking(r.getObject("booking_id", UUID.class), r.getObject("passenger_account_id", UUID.class),
                        r.getObject("trip_id", UUID.class), r.getString("status"), r.getLong("total_amount_vnd"),
                        time(r, "expires_at"), r.getInt("from_stop_index"), r.getInt("to_stop_index")), id)
                .stream().findFirst().orElse(null);
    }

    public Attempt byKey(UUID account, UUID key) {
        return jdbc.query("select * from payment_attempt where passenger_account_id = ? and request_key = ?",
                (r, n) -> attempt(r), account, key).stream().findFirst().orElse(null);
    }

    public Attempt byReference(String reference) {
        return jdbc.query("select * from payment_attempt where reference = ?", (r, n) -> attempt(r), reference)
                .stream().findFirst().orElse(null);
    }

    public Attempt attempt(UUID id) {
        return jdbc.queryForObject("select * from payment_attempt where attempt_id = ?", (r,n) -> attempt(r), id);
    }

    public List<Attempt> attempts(UUID booking) {
        return jdbc.query("select * from payment_attempt where booking_id = ? order by ordinal", (r, n) -> attempt(r), booking);
    }

    public String summary(UUID booking, Instant asOf) {
        var values = summaries(List.of(booking), asOf);
        if (!values.containsKey(booking)) throw new DataRetrievalFailureException("Booking unavailable");
        return values.get(booking);
    }

    public Map<UUID, String> summaries(List<UUID> bookings, Instant asOf) {
        var values = new LinkedHashMap<UUID, String>();
        if (bookings.isEmpty()) return values;
        var args = new ArrayList<Object>();
        args.add(ts(asOf));
        args.addAll(bookings);
        String placeholders = String.join(",", Collections.nCopies(bookings.size(), "?"));
        jdbc.query("""
                select b.booking_id, exists (select 1 from payment_transaction t join payment_attempt a using (attempt_id)
                        where a.booking_id=b.booking_id) as paid,
                    exists (select 1 from payment_attempt a where a.booking_id=b.booking_id
                        and a.status='Pending' and (a.result_unknown or a.expires_at<=?)) as unknown,
                    exists (select 1 from payment_attempt a where a.booking_id=b.booking_id
                        and a.status='Pending') as pending,
                    (select a.status from payment_attempt a where a.booking_id=b.booking_id
                        order by a.ordinal desc limit 1) as last_status
                from booking b where b.booking_id in (%s)
                """.formatted(placeholders), (RowCallbackHandler) r -> {
            String status = r.getBoolean("paid") ? "Succeeded" : r.getBoolean("unknown") ? "Unknown"
                    : r.getBoolean("pending") ? "Pending" : r.getString("last_status");
            if ("Succeeded".equals(status) && !r.getBoolean("paid"))
                throw new DataIntegrityViolationException("Missing verified payment");
            values.put(r.getObject("booking_id", UUID.class), status);
        }, args.toArray());
        return Collections.unmodifiableMap(values);
    }

    public Map<UUID, List<Refund>> historyRefunds(List<UUID> bookings) {
        var values = new LinkedHashMap<UUID, List<Refund>>();
        bookings.forEach(id -> values.put(id, new ArrayList<>()));
        if (bookings.isEmpty()) return values;
        String placeholders = String.join(",", Collections.nCopies(bookings.size(), "?"));
        jdbc.query("select * from refund_request where booking_id in (" + placeholders + ") order by created_at, refund_id",
                (RowCallbackHandler) r -> values.get(r.getObject("booking_id", UUID.class)).add(
                    refund(r)),
                bookings.toArray());
        values.replaceAll((id, rows) -> List.copyOf(rows));
        return Collections.unmodifiableMap(values);
    }

    public Map<UUID, List<Review>> historyReviews(List<UUID> bookings) {
        var values = new LinkedHashMap<UUID, List<Review>>();
        bookings.forEach(id -> values.put(id, new ArrayList<>()));
        if (bookings.isEmpty()) return values;
        String placeholders = String.join(",", Collections.nCopies(bookings.size(), "?"));
        jdbc.query("""
                select a.booking_id, c.* from reconciliation_case c join payment_attempt a using (attempt_id)
                where a.booking_id in (%s) order by c.created_at, c.reconciliation_id
                """.formatted(placeholders), (RowCallbackHandler) r ->
                values.get(r.getObject("booking_id", UUID.class)).add(new Review(r.getString("reason"),
                        r.getString("status"), r.getObject("affected_amount_vnd", Long.class))), bookings.toArray());
        values.replaceAll((id, rows) -> List.copyOf(rows));
        return Collections.unmodifiableMap(values);
    }

    public boolean insert(Attempt a) {
        return jdbc.update("""
                insert into payment_attempt(attempt_id, booking_id, passenger_account_id, request_key, reference,
                    ordinal, amount_vnd, status, created_at, expires_at, ip_address, next_query_at)
                values (?, ?, ?, ?, ?, ?, ?, 'Pending', ?, ?, ?, ?)
                on conflict (passenger_account_id, request_key) do nothing
                """, a.id(), a.booking(), a.passenger(), a.key(), a.reference(), a.ordinal(), a.amount(),
                ts(a.createdAt()), ts(a.expiresAt()), a.ip(), ts(a.createdAt().plusSeconds(30))) == 1;
    }

    public UUID receive(UUID attempt, String fingerprint, String json, Instant now) {
        jdbc.update("""
                insert into payment_inbox(inbox_id, attempt_id, fingerprint, result_json, received_at, next_retry_at)
                values (?, ?, ?, ?, ?, ?) on conflict (fingerprint) do nothing
                """, UUID.randomUUID(), attempt, fingerprint, json, ts(now), ts(now));
        return jdbc.queryForObject("select inbox_id from payment_inbox where fingerprint = ?", UUID.class, fingerprint);
    }

    public Inbox inbox(UUID id) {
        return jdbc.queryForObject("select * from payment_inbox where inbox_id = ?", (r, n) ->
                new Inbox(r.getObject("inbox_id", UUID.class), r.getObject("attempt_id", UUID.class),
                        r.getString("result_json"), time(r, "processed_at")), id);
    }

    public void processed(UUID id, Instant now) {
        jdbc.update("update payment_inbox set processed_at = ? where inbox_id = ?", ts(now), id);
    }

    public List<InboxClaim> claimInbox(Instant now, Instant leaseEnd, int batch) {
        UUID token = UUID.randomUUID();
        return jdbc.query("""
                with due as (select inbox_id from payment_inbox where processed_at is null and next_retry_at <= ?
                    and (claimed_until is null or claimed_until <= ?) order by next_retry_at, received_at, inbox_id
                    for update skip locked limit ?)
                update payment_inbox i set claim_token = ?, claimed_until = ?
                from due where i.inbox_id = due.inbox_id returning i.*
                """, (r,n) -> new InboxClaim(r.getObject("inbox_id", UUID.class), token, r.getInt("retry_count")),
                ts(now), ts(now), batch, token, ts(leaseEnd));
    }

    public void finishInbox(InboxClaim claim, Instant nextRetry, String errorCode) {
        jdbc.update("""
                update payment_inbox set claim_token = null, claimed_until = null, next_retry_at = ?,
                    retry_count = retry_count + ?, last_error_code = ? where inbox_id = ? and claim_token = ?
                """, ts(nextRetry), errorCode == null ? 0 : 1, errorCode, claim.id(), claim.token());
    }

    public Transaction transaction(String providerId) {
        return jdbc.query("select * from payment_transaction where provider_transaction_id = ?", (r, n) ->
                new Transaction(r.getObject("transaction_id", UUID.class), r.getObject("attempt_id", UUID.class),
                        r.getLong("amount_vnd")), providerId).stream().findFirst().orElse(null);
    }

    public UUID recordMoney(Attempt a, VnpayGateway.VerifiedResult result, Instant now) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                insert into payment_transaction(transaction_id, attempt_id, provider_transaction_id, amount_vnd, paid_at, verified_at)
                values (?, ?, ?, ?, ?, ?)
                """, id, a.id(), result.transactionNo(), result.amountVnd(), ts(result.paidAt()), ts(now));
        return id;
    }

    public void outcome(UUID attempt, String outcome) {
        jdbc.update("update payment_attempt set status = ?, result_unknown = false where attempt_id = ?", outcome, attempt);
    }

    public void unknown(UUID attempt) {
        jdbc.update("update payment_attempt set result_unknown = true where attempt_id = ? and status = 'Pending'", attempt);
    }

    public boolean holdsEligible(Booking b, Instant now) {
        Long seats = jdbc.queryForObject("select count(*) from booking_seat where booking_id = ?", Long.class, b.id());
        Long valid = jdbc.queryForObject("""
                select count(*) from booking_seat s where s.booking_id = ? and
                (select count(*) from seat_allocation a where a.booking_seat_id = s.booking_seat_id
                    and a.booking_id = s.booking_id and a.physical_seat_id = s.physical_seat_id
                    and a.kind = 'Hold' and a.released_at is null and a.expires_at > ?) = 1
                """, Long.class, b.id(), ts(now));
        Long total = jdbc.queryForObject("select coalesce(sum(fare_amount_vnd),0) from booking_seat where booking_id = ?", Long.class, b.id());
        return seats >= 1 && seats <= 6 && seats.equals(valid) && total == b.amount();
    }

    public boolean hasConflict(Booking b, Instant now) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                select exists(select 1 from seat_allocation a join booking other on other.booking_id = a.booking_id
                    join booking_seat own on own.booking_id = ? and own.physical_seat_id = a.physical_seat_id
                    where a.booking_id <> ? and a.trip_id = ? and a.from_stop_index < ? and a.to_stop_index > ?
                    and a.released_at is null and ((a.kind = 'Confirmed' and other.status = 'Confirmed')
                        or (a.kind = 'Hold' and other.status = 'Pending' and a.expires_at > ?)))
                """, Boolean.class, b.id(), b.id(), b.trip(), b.toIndex(), b.fromIndex(), ts(now)));
    }

    public void confirm(Booking b, UUID transaction, Instant now) {
        if (jdbc.update("update booking set status = 'Confirmed', fulfilled_by_transaction_id = ? where booking_id = ? and status = 'Pending' and expires_at > ?",
                transaction, b.id(), ts(now)) != 1) throw new IllegalStateException("Booking eligibility changed");
        jdbc.update("update seat_allocation set kind = 'Confirmed', expires_at = null where booking_id = ? and kind = 'Hold' and released_at is null",
                b.id());
        var seats = jdbc.queryForList("select booking_seat_id from booking_seat where booking_id = ? order by booking_seat_id", UUID.class, b.id());
        for (UUID seat : seats) {
            UUID id = UUID.randomUUID();
            jdbc.update("""
                    insert into ticket(ticket_id, booking_seat_id, booking_id, trip_id, physical_seat_id,
                        ticket_code, status, issued_at)
                    select ?, booking_seat_id, booking_id, ?, physical_seat_id, ?, 'Valid', ?
                    from booking_seat where booking_seat_id=? and booking_id=?
                    """, id, b.trip(), "TK-" + id.toString().replace("-", "").toUpperCase(java.util.Locale.ROOT),
                    ts(now), seat, b.id());
        }
    }

    public void review(Attempt a, UUID transaction, Long amount, String reason, Instant now) {
        jdbc.update("update payment_attempt set review_required = true, result_unknown = (status = 'Pending') where attempt_id = ?", a.id());
        jdbc.update("""
                insert into reconciliation_case(reconciliation_id, attempt_id, source_transaction_id, reason,
                    affected_amount_vnd, status, created_at) values (?, ?, ?, ?, ?, 'ReviewRequired', ?) on conflict do nothing
                """, UUID.randomUUID(), a.id(), transaction, reason, amount, ts(now));
        if (transaction != null && amount != null && amount > 0)
            ensureRefundObligation(a.booking(), transaction, amount, reason, now);
    }

    public Transaction verifiedFulfilment(UUID booking, UUID source) {
        return jdbc.query("""
                select t.* from payment_transaction t join payment_attempt a on a.attempt_id=t.attempt_id
                where a.booking_id=? and t.transaction_id=?
                """, (r,n) -> new Transaction(r.getObject("transaction_id", UUID.class), r.getObject("attempt_id", UUID.class),
                        r.getLong("amount_vnd")), booking, source).stream().findFirst().orElse(null);
    }

    public int ensureRefundObligation(UUID booking, UUID source, long target, String reason, Instant now) {
        return ensureRefundObligation(booking, source, target, reason, now, false);
    }

    public int ensureRefundObligation(UUID booking, UUID source, long target, String reason, Instant now, boolean autoRefund) {
        if (!org.springframework.transaction.support.TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Refund obligation requires a transaction");
        Long paid = jdbc.queryForObject("""
                select t.amount_vnd from payment_transaction t join payment_attempt a on a.attempt_id=t.attempt_id
                where t.transaction_id=? and a.booking_id=? for update of t
                """, Long.class, source, booking);
        if (target < 0 || target > paid) throw new DataIntegrityViolationException("Refund exceeds verified payment");
        long assigned = jdbc.queryForObject("select coalesce(sum(requested_amount_vnd),0) from refund_request where source_transaction_id=?", Long.class, source);
        if (assigned > paid) throw new DataIntegrityViolationException("Invalid existing refund obligations");
        long remaining = target - assigned;
        if (remaining <= 0) return 0;
        return jdbc.update("""
                insert into refund_request(refund_id, booking_id, source_transaction_id, requested_amount_vnd,
                    reason, status, created_at, idempotency_key, auto_dispatch) values (?, ?, ?, ?, ?, 'Pending', ?, ?, ?)
                on conflict (idempotency_key) do nothing
                """, UUID.randomUUID(), booking, source, remaining, reason, ts(now), source + ":" + reason + ":" + target,
                autoRefund && assigned == 0 && target < paid);
    }

    public List<Ticket> tickets(UUID booking) {
        return jdbc.query("""
                select t.* from ticket t join booking_seat s on s.booking_seat_id = t.booking_seat_id
                where s.booking_id = ? order by t.ticket_code
                """, (r,n) -> new Ticket(r.getObject("ticket_id", UUID.class), r.getString("ticket_code"),
                r.getObject("booking_seat_id", UUID.class), r.getString("status")), booking);
    }

    public Ticket ticketByCode(String code) {
        return jdbc.query("select * from ticket where upper(ticket_code) = upper(?)", (r,n) ->
                new Ticket(r.getObject("ticket_id", UUID.class), r.getString("ticket_code"),
                        r.getObject("booking_seat_id", UUID.class), r.getString("status")), code)
                .stream().findFirst().orElse(null);
    }

    public List<Review> reviews(UUID booking) {
        return jdbc.query("""
                select c.* from reconciliation_case c join payment_attempt a on a.attempt_id = c.attempt_id
                where a.booking_id = ? order by c.created_at, c.reconciliation_id
                """, (r,n) -> new Review(r.getString("reason"), r.getString("status"), r.getObject("affected_amount_vnd", Long.class)), booking);
    }

    public List<Refund> refunds(UUID booking) {
        return jdbc.query("select * from refund_request where booking_id = ? order by created_at, refund_id", (r,n) ->
                refund(r), booking);
    }

    private static Refund refund(ResultSet r) throws SQLException {
        String processing = "Manual";
        if (r.getBoolean("auto_dispatch")) {
            String providerStatus = r.getString("provider_refund_status");
            if (r.getObject("dispatch_started_at") == null) processing = "Queued";
            else if ("05".equals(providerStatus) || "06".equals(providerStatus)) processing = "Processing";
            else processing = "Review";
        }
        return new Refund(r.getObject("refund_id", UUID.class), r.getLong("requested_amount_vnd"),
                r.getString("status"), processing, time(r, "refund_verified_at"));
    }

    public RefundDispatch claimRefund(Instant now) {
        return jdbc.query("""
                with candidate as (
                    select refund_id from refund_request
                    where status = 'Pending' and auto_dispatch and dispatch_started_at is null
                    order by created_at, refund_id limit 1 for update skip locked
                )
                update refund_request r set dispatch_started_at = ?
                from candidate c, payment_transaction t, payment_attempt a
                where r.refund_id = c.refund_id and r.source_transaction_id = t.transaction_id
                    and t.attempt_id = a.attempt_id
                returning r.refund_id, r.requested_amount_vnd, t.provider_transaction_id, a.reference, a.created_at
                """, (r, n) -> new RefundDispatch(r.getObject("refund_id", UUID.class), r.getString("reference"),
                r.getString("provider_transaction_id"), r.getLong("requested_amount_vnd"), time(r, "created_at")), ts(now))
                .stream().findFirst().orElse(null);
    }

    public void recordRefund(UUID id, VnpayGateway.RefundResult result, Instant now) {
        jdbc.update("""
                update refund_request set status = ?, provider_refund_id = ?, provider_refund_status = ?,
                    refund_verified_at = ?
                where refund_id = ? and dispatch_started_at is not null
                    and status = 'Pending' and provider_refund_status is null
                """, result.outcome(), result.transactionNo(), result.providerStatus(),
                "Completed".equals(result.outcome()) ? ts(now) : null, id);
    }

    public void requestQuery(UUID booking, Instant now) {
        jdbc.update("update payment_attempt set next_query_at = ? where booking_id = ? and status = 'Pending'", ts(now), booking);
    }

    public List<QueryClaim> claimQueries(Instant now, Instant leaseEnd, int batch) {
        UUID token = UUID.randomUUID();
        return jdbc.query("""
                with due as (select attempt_id from payment_attempt where status = 'Pending' and next_query_at <= ?
                    and (claimed_until is null or claimed_until <= ?) order by next_query_at, attempt_id
                    for update skip locked limit ?)
                update payment_attempt a set claimed_until = ?, claim_token = ? from due where a.attempt_id = due.attempt_id returning a.*
                """, (r,n) -> new QueryClaim(attempt(r), token), ts(now), ts(now), batch, ts(leaseEnd), token);
    }

    public void queried(QueryClaim claim, Instant next, boolean unknown) {
        jdbc.update("""
                update payment_attempt set query_count = query_count + 1, next_query_at = ?,
                    result_unknown = (status = 'Pending' and (result_unknown or ?)), claimed_until = null, claim_token = null
                where attempt_id = ? and claim_token = ?
                """, ts(next), unknown, claim.attempt().id(), claim.token());
    }

    private static Attempt attempt(ResultSet r) throws SQLException {
        return new Attempt(r.getObject("attempt_id", UUID.class), r.getObject("booking_id", UUID.class),
                r.getObject("passenger_account_id", UUID.class), r.getObject("request_key", UUID.class),
                r.getString("reference"), r.getInt("ordinal"), r.getLong("amount_vnd"), r.getString("status"),
                time(r,"created_at"), time(r,"expires_at"), r.getString("ip_address"), r.getInt("query_count"), r.getBoolean("review_required"));
    }

    private static Instant time(ResultSet r, String column) throws SQLException {
        var value = r.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }
    private static OffsetDateTime ts(Instant time) { return time.atOffset(ZoneOffset.UTC); }
}
