package vn.edu.team11.coach.identity.infrastructure;

import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import vn.edu.team11.coach.identity.application.RegistrationAccounts;

@Repository
public class PostgresRegistrationAccounts implements RegistrationAccounts {
    private final JdbcTemplate jdbc;

    public PostgresRegistrationAccounts(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public boolean insertPassenger(UUID id, String fullName, String email, String phone, String passwordHash) {
        return jdbc.update("""
                INSERT INTO identity_account (account_id, full_name, email, phone, password_hash, role, status)
                VALUES (?, ?, ?, ?, ?, 'PASSENGER', 'ACTIVE')
                ON CONFLICT (lower(email)) DO NOTHING
                """, id, fullName, email, phone, passwordHash) == 1;
    }
}
