package vn.edu.team11.coach.identity.contract;

import java.util.Optional;
import java.util.UUID;

/** Identity-owned contact and status lookup by authenticated account ID. */
public interface AccountContactQuery {
    Optional<Contact> findByAccountId(UUID accountId);

    record Contact(UUID accountId, String fullName, String email, String phone, boolean active, String role) {}
}
