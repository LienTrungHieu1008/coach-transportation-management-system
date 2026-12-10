package vn.edu.team11.coach.identity.application;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class LoginService {
    private static final int MAX_FAILURES = 5;
    private static final long WINDOW_MS = Duration.ofMinutes(15).toMillis();
    private static final long RESTRICTION_MS = Duration.ofMinutes(5).toMillis();

    private final LoginAccounts accounts;
    private final PasswordEncoder passwords;
    private final Clock clock;
    private final String dummyHash;

    public LoginService(LoginAccounts accounts, PasswordEncoder passwords, @Qualifier("loginClock") Clock clock) {
        this.accounts = accounts;
        this.passwords = passwords;
        this.clock = clock;
        this.dummyHash = passwords.encode(UUID.randomUUID().toString());
    }

    @Transactional
    public Result authenticate(String email, String password) {
        var account = accounts.lockByEmail(email).orElse(null);
        if (account == null || !account.active()) {
            passwords.matches(password, dummyHash);
            return new Result(null, 0);
        }

        long now = clock.instant().toEpochMilli();
        long windowStart = now - WINDOW_MS;
        var failures = accounts.failureTimesNewestFirst(account.id());
        if (failures.size() >= MAX_FAILURES) {
            long retryIn = failures.getFirst() + RESTRICTION_MS - now;
            if (retryIn > 0) {
                return new Result(null, Math.ceilDiv(retryIn, 1000));
            }
            accounts.clearFailures(account.id());
            failures = List.of();
        }

        if (passwords.matches(password, account.passwordHash())) {
            accounts.clearFailures(account.id());
            return new Result(new Identity(account.id(), account.fullName(), account.role()), 0);
        }

        // Return an outcome so a refused login still commits the recorded failure.
        accounts.recordFailure(account.id(), now, windowStart);
        long recentFailures = failures.stream().filter(at -> at >= windowStart).count();
        return new Result(null, recentFailures + 1 >= MAX_FAILURES ? RESTRICTION_MS / 1000 : 0);
    }

    public record Identity(UUID accountId, String fullName, String role) {}

    public record Result(Identity identity, long retryAfterSeconds) {}
}
