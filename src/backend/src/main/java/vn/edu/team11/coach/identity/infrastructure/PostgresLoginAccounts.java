package vn.edu.team11.coach.identity.infrastructure;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.edu.team11.coach.identity.application.LoginAccounts;

@Repository
public class PostgresLoginAccounts implements LoginAccounts {
    private final JdbcTemplate jdbc;

    public PostgresLoginAccounts(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Account> lockByEmail(String email) {
        // Serialize the attempt count for this account across requests and application instances.
        return jdbc.query("""
                SELECT account_id, full_name, role, password_hash, status
                FROM identity_account
                WHERE lower(email) = lower(?)
                FOR UPDATE
                """, (rs, row) -> new Account(rs.getObject("account_id", UUID.class), rs.getString("full_name"),
                rs.getString("role"), rs.getString("password_hash"), "ACTIVE".equals(rs.getString("status"))),
                email).stream().findFirst();
    }

    @Override
    public List<Long> failureTimesNewestFirst(UUID accountId) {
        return jdbc.queryForList("""
                SELECT failed_at_ms FROM identity_login_failure
                WHERE account_id = ? ORDER BY failed_at_ms DESC
                """, Long.class, accountId);
    }

    @Override
    public void clearFailures(UUID accountId) {
        jdbc.update("DELETE FROM identity_login_failure WHERE account_id = ?", accountId);
    }

    @Override
    public void recordFailure(UUID accountId, long failedAt, long windowStart) {
        jdbc.update("DELETE FROM identity_login_failure WHERE account_id = ? AND failed_at_ms < ?",
                accountId, windowStart);
        jdbc.update("INSERT INTO identity_login_failure (account_id, failed_at_ms) VALUES (?, ?)",
                accountId, failedAt);
    }
}
