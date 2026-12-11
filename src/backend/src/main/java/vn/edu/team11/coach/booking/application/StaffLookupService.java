package vn.edu.team11.coach.booking.application;

import java.util.Comparator;
import java.util.List;
import java.util.Objects;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** UC-S02 Look Up Booking: read-only, never checks anyone in (BR-S02-04). */
@Service
public class StaffLookupService {
    public static final int MAX_RESULTS = 50;
    private static final Comparator<StaffBookingRecord> ORDER = Comparator
            .comparing(StaffBookingRecord::plannedBoardingTime)
            .thenComparing(StaffBookingRecord::bookingReference);

    private final ObjectProvider<StaffTicketRecords> records;

    public StaffLookupService(ObjectProvider<StaffTicketRecords> records) {
        this.records = records;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public StaffLookupResult lookup(StaffLookupKey key) {
        Objects.requireNonNull(key, "key");
        var port = records.getIfAvailable();
        if (port == null) {
            throw new StaffRecordsUnavailableException("Booking and Ticket records are not available");
        }
        List<StaffBookingRecord> rows;
        try {
            rows = port.lookup(key, MAX_RESULTS + 1);
        } catch (DataAccessException | TransactionException failure) {
            throw new StaffRecordsUnavailableException("Lookup failed", failure);
        }
        if (rows == null || rows.stream().anyMatch(Objects::isNull) || rows.size() > MAX_RESULTS + 1) {
            throw new StaffRecordsUnavailableException("Unverified lookup result");
        }
        // Each match stays a separate record; Staff chooses explicitly (BR-S02-01).
        var ordered = rows.stream().sorted(ORDER).toList();
        boolean truncated = ordered.size() > MAX_RESULTS;
        return new StaffLookupResult(truncated ? ordered.subList(0, MAX_RESULTS) : ordered, truncated);
    }
}
