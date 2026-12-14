package vn.edu.team11.coach.identity.infrastructure;

import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import vn.edu.team11.coach.identity.contract.AccountContactQuery;

@Repository
public class PostgresAccountContactQuery implements AccountContactQuery {
    private final JdbcTemplate jdbc;

    public PostgresAccountContactQuery(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Contact> findByAccountId(UUID accountId) {
        return jdbc.query("""
                SELECT account_id, full_name, email, phone, status, role
                FROM identity_account
                WHERE account_id = ?
                """, (rs, row) -> new Contact(rs.getObject("account_id", UUID.class),
                rs.getString("full_name"), rs.getString("email"), rs.getString("phone"),
                "ACTIVE".equals(rs.getString("status")), rs.getString("role")), accountId)
                .stream().findFirst();
    }
}
