package vn.edu.team11.coach.trip.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import vn.edu.team11.coach.trip.application.TripAiReadService;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;

class PostgresTripQueryOperationalFailureTest {

    private boolean priorActive;
    private boolean priorReadOnly;
    private Integer priorIsolation;

    @BeforeEach
    void openSimulatedReadOnlyTransaction() {
        priorActive = TransactionSynchronizationManager.isActualTransactionActive();
        priorReadOnly = TransactionSynchronizationManager.isCurrentTransactionReadOnly();
        priorIsolation = TransactionSynchronizationManager.getCurrentTransactionIsolationLevel();
        TransactionSynchronizationManager.setActualTransactionActive(true);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(true);
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(Isolation.REPEATABLE_READ.value());
    }

    @AfterEach
    void restoreTransactionSynchronization() {
        TransactionSynchronizationManager.setCurrentTransactionIsolationLevel(priorIsolation);
        TransactionSynchronizationManager.setCurrentTransactionReadOnly(priorReadOnly);
        TransactionSynchronizationManager.setActualTransactionActive(priorActive);
    }

    @Test
    @SuppressWarnings("unchecked")
    void dataAccessFailureMapsToTripDataUnavailable() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TripAiReadService aiReads = mock(TripAiReadService.class);
        when(jdbc.queryForObject("SHOW transaction_isolation", String.class)).thenReturn("repeatable read");
        when(jdbc.queryForObject("SELECT current_setting('transaction_read_only')::boolean", Boolean.class))
                .thenReturn(Boolean.TRUE);
        when(jdbc.query(anyString(), any(RowMapper.class), any(Object[].class)))
                .thenThrow(new DataAccessResourceFailureException("DB down"));

        var adapter = new PostgresTripQueryAdapter(jdbc, aiReads);
        UUID tripId = UUID.randomUUID();

        assertThatThrownBy(() -> adapter.getOperationalTripFacts(tripId))
                .isInstanceOf(TripQueryException.class)
                .satisfies(ex -> assertThat(((TripQueryException) ex).getCode())
                        .isEqualTo(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE));

        assertThatThrownBy(() -> adapter.getOperationalTripsFacts(List.of(tripId)))
                .isInstanceOf(TripQueryException.class)
                .satisfies(ex -> assertThat(((TripQueryException) ex).getCode())
                        .isEqualTo(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE));
    }

    @Test
    void snapshotVerificationFailureMapsToTripDataUnavailable() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TripAiReadService aiReads = mock(TripAiReadService.class);
        when(jdbc.queryForObject(eq("SHOW transaction_isolation"), eq(String.class)))
                .thenThrow(new DataAccessResourceFailureException("Connection lost"));

        var adapter = new PostgresTripQueryAdapter(jdbc, aiReads);
        UUID tripId = UUID.randomUUID();

        assertThatThrownBy(() -> adapter.getOperationalTripFacts(tripId))
                .isInstanceOf(TripQueryException.class)
                .satisfies(ex -> assertThat(((TripQueryException) ex).getCode())
                        .isEqualTo(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE));
    }

    @Test
    void emptyBatchVerifiesSpringTransactionContextWithoutIssuingJdbcQueries() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        TripAiReadService aiReads = mock(TripAiReadService.class);

        var adapter = new PostgresTripQueryAdapter(jdbc, aiReads);

        assertThat(adapter.getOperationalTripsFacts(List.of())).isEmpty();
        verifyNoInteractions(jdbc);
    }
}
