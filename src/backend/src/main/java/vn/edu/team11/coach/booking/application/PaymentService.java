package vn.edu.team11.coach.booking.application;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.MultiValueMap;

import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.booking.infrastructure.PaymentRepository;
import vn.edu.team11.coach.booking.infrastructure.PaymentRepository.Attempt;
import vn.edu.team11.coach.booking.infrastructure.PaymentRepository.Booking;
import vn.edu.team11.coach.booking.infrastructure.VnpayGateway;
import vn.edu.team11.coach.booking.infrastructure.VnpayGateway.VerifiedResult;
import vn.edu.team11.coach.trip.contract.TripStatus;

@Service
public class PaymentService {
    private final PaymentRepository repository;
    private final ObjectProvider<BookingInputs.PaymentTrips> trips;
    private final ObjectProvider<BookingInputs.Passengers> passengers;
    private final VnpayGateway gateway;
    private final Clock clock;
    private final ObjectMapper json;
    private final TransactionTemplate write;
    private final TransactionTemplate read;

    public PaymentService(PaymentRepository repository,
            ObjectProvider<BookingInputs.PaymentTrips> trips, ObjectProvider<BookingInputs.Passengers> passengers,
            VnpayGateway gateway, @Qualifier("bookingClock") Clock clock, ObjectMapper json,
            PlatformTransactionManager transactions) {
        this.repository = repository;
        this.trips = trips;
        this.passengers = passengers;
        this.gateway = gateway;
        this.clock = clock;
        this.json = json;
        this.write = new TransactionTemplate(transactions);
        write.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        write.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
        this.read = new TransactionTemplate(transactions);
        read.setReadOnly(true);
        read.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    }

    public record AttemptView(UUID attemptId, String reference, int attemptOrdinal, long amountVnd, String status,
                              Instant expiresAt, URI checkoutUrl, String checkoutMode, boolean created) {}
    public record AttemptStatus(UUID attemptId, String reference, int attemptOrdinal, long amountVnd, String status) {}
    public record Status(UUID bookingId, String bookingStatus, Instant expiresAt, Instant serverTime,
                         String paymentStatus, List<AttemptStatus> attempts, List<PaymentRepository.Ticket> tickets,
                         List<PaymentRepository.Review> reconciliation, List<PaymentRepository.Refund> refunds) {}

    public AttemptView create(UUID account, UUID bookingId, UUID key, String ip) {
        if (key == null) throw new BookingProblem("INVALID_REQUEST");
        gateway.requireAvailable();
        return write.execute(tx -> {
            activePassenger(account);
            var booking = owned(account, bookingId, false);
            var previous = repository.byKey(account, key);
            if (previous != null) return replay(previous, bookingId);
            var port = tripAccess();
            port.lockForPayment(booking.trip());
            booking = owned(account, bookingId, true);
            previous = repository.byKey(account, key);
            if (previous != null) return replay(previous, bookingId);
            Instant asOf = now();
            if (!eligible(booking, asOf, port)) throw new BookingProblem("BOOKING_NOT_PAYABLE");
            if (!asOf.truncatedTo(ChronoUnit.SECONDS).isBefore(booking.expiry().truncatedTo(ChronoUnit.SECONDS)))
                throw new BookingProblem("BOOKING_NOT_PAYABLE");
            var attempts = repository.attempts(bookingId);
            if (attempts.stream().anyMatch(a -> a.status().equals("Pending"))) throw new BookingProblem("PAYMENT_PENDING");
            if (attempts.size() >= 3) throw new BookingProblem("PAYMENT_ATTEMPTS_EXHAUSTED");
            if (booking.amount() <= 0 || booking.amount() > 9_999_999_999L) throw new BookingProblem("PAYMENT_AMOUNT_UNSUPPORTED");
            UUID id = UUID.randomUUID();
            var a = new Attempt(id, bookingId, account, key, id.toString().replace("-", ""), attempts.size() + 1,
                    booking.amount(), "Pending", asOf, booking.expiry(), ip, 0, false);
            gateway.createPaymentUrl(checkout(a));
            if (!repository.insert(a)) return replay(repository.byKey(account, key), bookingId);
            return view(a, true, true);
        });
    }

    private AttemptView replay(Attempt a, UUID booking) {
        if (a == null || !a.booking().equals(booking)) throw new BookingProblem("IDEMPOTENCY_CONFLICT");
        var b = repository.booking(booking, false);
        boolean payable = false;
        if (a.status().equals("Pending") && b.status().equals("Pending") && now().isBefore(b.expiry())) {
            var port = tripAccess();
            port.lockForPayment(b.trip());
            b = repository.booking(booking, true);
            payable = eligible(b, now(), port);
        }
        return view(repository.attempt(a.id()), false, payable);
    }

    private AttemptView view(Attempt a, boolean created, boolean payable) {
        URI url = payable && a.status().equals("Pending") && now().isBefore(a.expiresAt())
                ? gateway.createPaymentUrl(checkout(a)) : null;
        return new AttemptView(a.id(), a.reference(), a.ordinal(), a.amount(), a.status(), a.expiresAt(), url, "SANDBOX", created);
    }

    private static VnpayGateway.Checkout checkout(Attempt a) {
        return new VnpayGateway.Checkout(a.reference(), a.amount(), a.createdAt(), a.expiresAt(), a.ip());
    }

    public Status status(UUID account, UUID bookingId) {
        return read.execute(tx -> {
            var booking = owned(account, bookingId, false);
            var attempts = repository.attempts(bookingId).stream().map(a -> new AttemptStatus(a.id(), a.reference(),
                    a.ordinal(), a.amount(), a.status())).toList();
            Instant asOf = now();
            return new Status(bookingId, booking.status(), booking.expiry(), asOf, repository.summary(bookingId, asOf), attempts,
                    repository.tickets(bookingId), repository.reviews(bookingId), repository.refunds(bookingId));
        });
    }

    public void requestReconciliation(UUID account, UUID bookingId) {
        write.executeWithoutResult(tx -> {
            owned(account, bookingId, true);
            repository.requestQuery(bookingId, now());
        });
    }

    public String ipn(MultiValueMap<String, String> parameters) {
        var attempt = notification(parameters);
        VerifiedResult result;
        try {
            result = gateway.verifyNotification(parameters, attempt.reference(), attempt.amount());
        } catch (VnpayGateway.InvalidResultException failure) {
            if (failure.error() != VnpayGateway.ResultError.INVALID_SIGNATURE
                    && failure.error() != VnpayGateway.ResultError.INVALID_MERCHANT) {
                write.executeWithoutResult(tx -> repository.review(attempt, null, null, failure.error().name(), now()));
            }
            throw failure;
        }
        return accept(attempt, result) ? "00" : "02";
    }

    public UUID bookingFor(UUID account, String reference) {
        if (!reference.matches("[A-Za-z0-9]{1,100}")) throw new BookingProblem("INVALID_REQUEST");
        return read.execute(tx -> {
            var attempt = repository.byReference(reference);
            if (attempt == null || !account.equals(attempt.passenger())) throw new BookingProblem("PAYMENT_NOT_FOUND");
            owned(account, attempt.booking(), false);
            return attempt.booking();
        });
    }

    public String verifyReturn(MultiValueMap<String, String> parameters) {
        var attempt = notification(parameters);
        gateway.verifyNotification(parameters, attempt.reference(), attempt.amount());
        return attempt.reference();
    }

    private Attempt notification(MultiValueMap<String, String> parameters) {
        gateway.verifyAuthenticity(parameters);
        var refs = parameters.get("vnp_TxnRef");
        if (refs == null || refs.size() != 1 || refs.getFirst() == null || !refs.getFirst().matches("[A-Za-z0-9]{1,100}"))
            throw new BookingProblem("INVALID_REQUEST");
        var a = repository.byReference(refs.getFirst());
        if (a == null) throw new BookingProblem("PAYMENT_NOT_FOUND");
        return a;
    }

    public boolean accept(Attempt attempt, VerifiedResult result) {
        if (!attempt.reference().equals(result.reference()) || attempt.amount() != result.amountVnd())
            throw new BookingProblem("PAYMENT_UNAVAILABLE");
        String body = encode(result);
        UUID inbox = write.execute(tx -> repository.receive(attempt.id(), fingerprint(body), body, now()));
        return apply(inbox);
    }

    public boolean apply(UUID inboxId) {
        return Boolean.TRUE.equals(write.execute(tx -> {
            var event = repository.inbox(inboxId);
            if (event.processedAt() != null) return false;
            var attempt = repository.attempt(event.attempt());
            var initial = repository.booking(attempt.booking(), false);
            var port = tripAccess();
            port.lockForPayment(initial.trip());
            var booking = repository.booking(initial.id(), true);
            event = repository.inbox(inboxId);
            if (event.processedAt() != null) return false;
            attempt = repository.attempt(event.attempt());
            var result = decode(event.json());
            Instant asOf = now();
            switch (result.outcome()) {
                case SUCCEEDED -> {
                    var money = repository.transaction(result.transactionNo());
                    if (money == null) {
                        UUID transaction = repository.recordMoney(attempt, result, asOf);
                        boolean payable = attempt.amount() == booking.amount() && eligible(booking, asOf, port);
                        Instant confirmationTime = now();
                        if (payable && confirmationTime.isBefore(booking.expiry())) repository.confirm(booking, transaction, confirmationTime);
                        else repository.review(attempt, transaction, result.amountVnd(), "UNSERVED_PAYMENT", asOf);
                        repository.outcome(attempt.id(), "Succeeded");
                    } else if (!money.attempt().equals(attempt.id()) || money.amount() != result.amountVnd()) {
                        repository.review(attempt, null, null, "PROVIDER_TRANSACTION_CONFLICT", asOf);
                    }
                }
                case FAILED, CANCELLED -> {
                    if (attempt.status().equals("Pending")) repository.outcome(attempt.id(),
                            result.outcome() == VnpayGateway.Outcome.FAILED ? "Failed" : "Cancelled");
                    else if (attempt.status().equals("Succeeded"))
                        repository.review(attempt, null, null, "CONFLICTING_RESULT", asOf);
                }
                case PENDING -> repository.unknown(attempt.id());
            }
            repository.processed(inboxId, asOf);
            return true;
        }));
    }

    public void recover(int batch, Duration timeout, Duration maxBackoff, Duration reviewAfter, Duration reviewInterval) {
        Instant inboxTime = now();
        var inboxes = write.execute(tx -> repository.claimInbox(inboxTime,
                inboxTime.plus(timeout.multipliedBy(batch + 1L)).plusSeconds(30), batch));
        for (var inbox : inboxes) {
            String error = null;
            try { apply(inbox.id()); }
            catch (RuntimeException failure) { error = "APPLY_FAILED"; }
            String lastError = error;
            Duration delay = Duration.ofSeconds(Math.min(maxBackoff.toSeconds(),
                    30L << Math.min(inbox.retryCount(), 10)));
            write.executeWithoutResult(tx -> repository.finishInbox(inbox, now().plus(delay), lastError));
        }
        Instant asOf = now();
        var claimed = write.execute(tx -> repository.claimQueries(asOf,
                asOf.plus(timeout.multipliedBy(batch + 1L)).plusSeconds(30), batch));
        for (var claim : claimed) {
            var attempt = claim.attempt();
            boolean unresolved = Duration.between(attempt.createdAt(), asOf).compareTo(reviewAfter) >= 0;
            boolean unknown = false;
            try {
                accept(attempt, gateway.query(attempt.reference(), attempt.amount(), attempt.createdAt(), now(), attempt.ip()));
            } catch (RuntimeException failure) {
                unknown = true;
                if (failure instanceof VnpayGateway.InvalidResultException invalid
                        && invalid.error() != VnpayGateway.ResultError.INVALID_SIGNATURE
                        && invalid.error() != VnpayGateway.ResultError.INVALID_MERCHANT)
                    write.executeWithoutResult(tx -> repository.review(attempt, null, null, invalid.error().name(), now()));
            } finally {
                if (unresolved && repository.attempt(attempt.id()).status().equals("Pending"))
                    write.executeWithoutResult(tx -> repository.review(attempt, null, null, "UNRESOLVED_PAYMENT", now()));
                Duration delay = unresolved ? reviewInterval : Duration.ofSeconds(Math.min(maxBackoff.toSeconds(),
                        30L << Math.min(attempt.queryCount(), 10)));
                boolean resultUnknown = unknown || unresolved;
                write.executeWithoutResult(tx -> repository.queried(claim, now().plus(delay), resultUnknown));
            }
        }
    }

    private boolean eligible(Booking booking, Instant asOf, BookingInputs.PaymentTrips port) {
        TripStatus status = port.paymentStatus(booking.trip());
        if (status == null) throw new BookingProblem("PAYMENT_UNAVAILABLE");
        asOf = now();
        if (status != TripStatus.Scheduled || !booking.status().equals("Pending") || !asOf.isBefore(booking.expiry())
                || !repository.holdsEligible(booking, asOf)) return false;
        return !repository.hasConflict(booking, asOf);
    }

    private Booking owned(UUID account, UUID id, boolean lock) {
        var b = repository.booking(id, lock);
        if (b == null || !b.passenger().equals(account)) throw new BookingProblem("BOOKING_NOT_FOUND");
        return b;
    }

    private void activePassenger(UUID account) {
        var port = passengers.getIfAvailable();
        if (port == null) throw new BookingProblem("PAYMENT_UNAVAILABLE");
        var contact = port.getContact(account);
        if (contact == null || !account.equals(contact.accountId())) throw new BookingProblem("PAYMENT_UNAVAILABLE");
        if (!contact.active()) throw new BookingProblem("UNAUTHENTICATED");
        if (!"PASSENGER".equals(contact.role())) throw new BookingProblem("ACCESS_DENIED");
    }

    private BookingInputs.PaymentTrips tripAccess() {
        var port = trips.getIfAvailable();
        if (port == null) throw new BookingProblem("PAYMENT_UNAVAILABLE");
        return port;
    }
    private Instant now() { return clock.instant().truncatedTo(ChronoUnit.MICROS); }
    private String encode(VerifiedResult result) {
        try { return json.writeValueAsString(result); }
        catch (JsonProcessingException failure) { throw new IllegalStateException("Unable to encode verified payment", failure); }
    }
    private VerifiedResult decode(String body) {
        try { return json.readValue(body, VerifiedResult.class); }
        catch (JsonProcessingException failure) { throw new IllegalStateException("Invalid stored payment result", failure); }
    }
    private static String fingerprint(String body) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8))); }
        catch (NoSuchAlgorithmException failure) { throw new IllegalStateException("SHA-256 unavailable", failure); }
    }
}
