package vn.edu.team11.coach.booking.infrastructure;

import java.math.BigDecimal;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class BookingOverviewQuery {
    private final JdbcTemplate jdbc;

    public BookingOverviewQuery(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public Overview read() {
        return jdbc.queryForObject("""
                SELECT
                    (SELECT count(*) FROM booking) AS booking_count,
                    tickets.valid_count,
                    tickets.checked_in_count,
                    tickets.cancelled_count,
                    (SELECT coalesce(sum(amount_vnd), 0) FROM payment_transaction) AS verified_payment_amount,
                    (SELECT count(DISTINCT source_transaction_id)
                     FROM reconciliation_case WHERE status = 'ReviewRequired') AS reconciliation_count
                FROM (
                    SELECT count(*) FILTER (WHERE status = 'Valid') AS valid_count,
                           count(*) FILTER (WHERE status = 'CheckedIn') AS checked_in_count,
                           count(*) FILTER (WHERE status = 'Cancelled') AS cancelled_count
                    FROM ticket
                ) tickets
                """, (row, index) -> new Overview(row.getLong("booking_count"),
                    new TicketCounts(row.getLong("valid_count"), row.getLong("checked_in_count"),
                            row.getLong("cancelled_count")),
                    row.getBigDecimal("verified_payment_amount"), row.getLong("reconciliation_count")));
    }

    public record Overview(long bookingCount, TicketCounts ticketCounts, BigDecimal verifiedPaymentAmountVnd,
                           long transactionsRequiringReconciliation) { }

    public record TicketCounts(long valid, long checkedIn, long cancelled) { }
}
