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
                    payments.verified_amount,
                    refunds.pending_amount,
                    refunds.completed_amount,
                    payments.verified_amount - refunds.completed_amount AS net_amount,
                    (SELECT count(DISTINCT source_transaction_id)
                     FROM reconciliation_case WHERE status = 'ReviewRequired') AS reconciliation_count
                FROM (
                    SELECT count(*) FILTER (WHERE status = 'Valid') AS valid_count,
                           count(*) FILTER (WHERE status = 'CheckedIn') AS checked_in_count,
                           count(*) FILTER (WHERE status = 'Cancelled') AS cancelled_count
                    FROM ticket
                ) tickets
                CROSS JOIN (
                    SELECT coalesce(sum(amount_vnd), 0) AS verified_amount FROM payment_transaction
                ) payments
                CROSS JOIN (
                    SELECT coalesce(sum(requested_amount_vnd) FILTER (WHERE status = 'Pending'), 0) AS pending_amount,
                           coalesce(sum(requested_amount_vnd) FILTER (WHERE status = 'Completed'), 0) AS completed_amount
                    FROM refund_request
                ) refunds
                """, (row, index) -> new Overview(row.getLong("booking_count"),
                    new TicketCounts(row.getLong("valid_count"), row.getLong("checked_in_count"),
                            row.getLong("cancelled_count")),
                    row.getBigDecimal("verified_amount"), row.getBigDecimal("pending_amount"),
                    row.getBigDecimal("completed_amount"), row.getBigDecimal("net_amount"),
                    row.getLong("reconciliation_count")));
    }

    public record Overview(long bookingCount, TicketCounts ticketCounts, BigDecimal verifiedPaymentAmountVnd,
                           BigDecimal pendingRefundAmountVnd, BigDecimal completedRefundAmountVnd,
                           BigDecimal netCollectedAmountVnd, long transactionsRequiringReconciliation) { }

    public record TicketCounts(long valid, long checkedIn, long cancelled) { }
}
