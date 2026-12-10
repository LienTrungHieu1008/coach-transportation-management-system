package vn.edu.team11.coach.identity.application;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface LoginAccounts {
    Optional<Account> lockByEmail(String email);

    List<Long> failureTimesNewestFirst(UUID accountId);

    void clearFailures(UUID accountId);

    void recordFailure(UUID accountId, long failedAt, long windowStart);

    record Account(UUID id, String fullName, String role, String passwordHash, boolean active) {}
}
