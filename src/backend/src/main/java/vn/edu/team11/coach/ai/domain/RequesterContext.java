package vn.edu.team11.coach.ai.domain;

import java.util.UUID;

/**
 * Trusted server-side identity context derived exclusively from Spring Security / HttpSession.
 * Never bound from request JSON.
 */
public record RequesterContext(
        UUID accountId,
        String role,
        boolean authenticated,
        String principalKey) {

    public RequesterContext {
        if (principalKey == null || principalKey.isBlank()) {
            throw new IllegalArgumentException("principalKey must not be blank");
        }
        principalKey = principalKey.trim();
        role = (role == null || role.isBlank()) ? null : role.trim();
        if (authenticated && (accountId == null || role == null)) {
            throw new IllegalArgumentException("Authenticated RequesterContext requires accountId and role");
        }
        if (!authenticated) {
            accountId = null;
            role = null;
        }
    }

    public static RequesterContext anonymous(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            throw new IllegalArgumentException("sessionId must not be blank");
        }
        return new RequesterContext(null, null, false, "session:" + sessionId.trim());
    }

    public static RequesterContext authenticated(UUID accountId, String role) {
        if (accountId == null) {
            throw new IllegalArgumentException("accountId must not be null");
        }
        return new RequesterContext(accountId, role, true, "account:" + accountId);
    }

    public boolean isAuthenticatedPassenger() {
        return authenticated && accountId != null && "PASSENGER".equals(role);
    }

    public boolean isAuthenticatedNonPassenger() {
        return authenticated && !"PASSENGER".equals(role);
    }
}
