package vn.edu.team11.coach.booking.infrastructure;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.IllegalTransactionStateException;

import vn.edu.team11.coach.booking.api.BookingHoldController;
import vn.edu.team11.coach.booking.application.BookingHoldService;
import vn.edu.team11.coach.booking.domain.BookingProblem;
import vn.edu.team11.coach.trip.contract.NewSaleTripFacts;
import vn.edu.team11.coach.trip.contract.TripOperationsErrorCode;
import vn.edu.team11.coach.trip.contract.TripOperationsException;
import vn.edu.team11.coach.trip.contract.TripOperationsPort;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;
import vn.edu.team11.coach.trip.contract.TripQueryPort;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TripBookingInputsAdapterTests {
    private static final UUID TRIP = UUID.randomUUID();
    private static final UUID FROM = UUID.randomUUID();
    private static final UUID TO = UUID.randomUUID();
    private static final UUID SEAT = UUID.randomUUID();
    private static final Instant AS_OF = Instant.parse("2026-12-01T00:00:00Z");

    @Test
    void springMandatoryTransactionViolationIsInternalErrorNotTripUnavailable() {
        TripOperationsPort operations = mock(TripOperationsPort.class);
        var adapter = new TripBookingInputsAdapter(operations, mock(TripQueryPort.class));
        when(operations.discoverAssignedVehicleId(TRIP))
                .thenThrow(new IllegalTransactionStateException("No existing transaction"));

        BookingProblem result = catchThrowableOfType(() -> adapter.lockForBooking(TRIP), BookingProblem.class);
        assertThat(result.code()).isEqualTo("INTERNAL_ERROR");
        assertThat(new BookingHoldController(mock(BookingHoldService.class), new ObjectMapper())
                .bookingFailure(result).getStatusCode().value()).isEqualTo(500);
    }

    @ParameterizedTest
    @MethodSource("operationErrors")
    void mapsEveryTripOperationsFailureToApprovedBookingCodeAndStatus(
            TripOperationsErrorCode tripCode, String bookingCode, int httpStatus) {
        TripOperationsPort operations = mock(TripOperationsPort.class);
        var adapter = new TripBookingInputsAdapter(operations, mock(TripQueryPort.class));
        when(operations.discoverAssignedVehicleId(TRIP))
                .thenThrow(new TripOperationsException(tripCode, "Trip failure"));

        BookingProblem result = catchThrowableOfType(() -> adapter.lockForBooking(TRIP), BookingProblem.class);
        assertThat(result.code()).isEqualTo(bookingCode);
        assertThat(new BookingHoldController(mock(BookingHoldService.class), new ObjectMapper())
                .bookingFailure(result).getStatusCode().value()).isEqualTo(httpStatus);
    }

    static Stream<Arguments> operationErrors() {
        return Stream.of(
                Arguments.of(TripOperationsErrorCode.TRIP_NOT_FOUND, "TRIP_NOT_FOUND", 404),
                Arguments.of(TripOperationsErrorCode.VEHICLE_NOT_FOUND, "ESSENTIAL_DATA_INCOMPLETE", 409),
                Arguments.of(TripOperationsErrorCode.VEHICLE_INACTIVE_FOR_NEW_SALE, "TRIP_NOT_BOOKABLE", 409),
                Arguments.of(TripOperationsErrorCode.TRIP_NOT_OPEN_FOR_NEW_SALE, "TRIP_NOT_BOOKABLE", 409),
                Arguments.of(TripOperationsErrorCode.STOP_NOT_SERVED, "STOP_NOT_SERVED", 422),
                Arguments.of(TripOperationsErrorCode.INVALID_SEGMENT, "INVALID_SEGMENT", 422),
                Arguments.of(TripOperationsErrorCode.SEAT_NOT_ON_ASSIGNED_VEHICLE, "SEAT_NOT_IN_LAYOUT", 422),
                Arguments.of(TripOperationsErrorCode.STALE_DISCOVERY, "BOOKING_UNAVAILABLE", 503),
                Arguments.of(TripOperationsErrorCode.ESSENTIAL_DATA_INCOMPLETE, "ESSENTIAL_DATA_INCOMPLETE", 409),
                Arguments.of(TripOperationsErrorCode.TRIP_DATA_UNAVAILABLE, "BOOKING_UNAVAILABLE", 503),
                Arguments.of(TripOperationsErrorCode.INVALID_TRANSACTION, "INTERNAL_ERROR", 500),
                Arguments.of(TripOperationsErrorCode.LOCK_ORDER_VIOLATION, "INTERNAL_ERROR", 500));
    }

    @ParameterizedTest
    @MethodSource("queryErrors")
    void mapsEveryTripQueryFailureToApprovedBookingCodeAndStatus(
            TripQueryErrorCode tripCode, String bookingCode, int httpStatus) {
        TripOperationsPort operations = mock(TripOperationsPort.class);
        TripQueryPort queries = mock(TripQueryPort.class);
        var adapter = new TripBookingInputsAdapter(operations, queries);
        when(operations.readNewSalePreview(TRIP, FROM, TO, List.of(SEAT), AS_OF))
                .thenReturn(mock(NewSaleTripFacts.class));
        when(queries.getSeatAvailabilityFacts(TRIP, FROM, TO, AS_OF))
                .thenThrow(new TripQueryException(tripCode, "Query failure"));

        BookingProblem result = catchThrowableOfType(() -> adapter.getBookingFacts(
                TRIP, null, FROM, TO, List.of(SEAT), AS_OF), BookingProblem.class);
        assertThat(result.code()).isEqualTo(bookingCode);
        assertThat(new BookingHoldController(mock(BookingHoldService.class), new ObjectMapper())
                .bookingFailure(result).getStatusCode().value()).isEqualTo(httpStatus);
    }

    static Stream<Arguments> queryErrors() {
        return Stream.of(
                Arguments.of(TripQueryErrorCode.TRIP_NOT_FOUND, "TRIP_NOT_FOUND", 404),
                Arguments.of(TripQueryErrorCode.STOP_NOT_SERVED, "STOP_NOT_SERVED", 422),
                Arguments.of(TripQueryErrorCode.INVALID_SEGMENT, "INVALID_SEGMENT", 422),
                Arguments.of(TripQueryErrorCode.INVALID_SEARCH_CRITERIA, "INTERNAL_ERROR", 500),
                Arguments.of(TripQueryErrorCode.TRIP_NOT_BOOKABLE, "TRIP_NOT_BOOKABLE", 409),
                Arguments.of(TripQueryErrorCode.ESSENTIAL_DATA_INCOMPLETE, "ESSENTIAL_DATA_INCOMPLETE", 409),
                Arguments.of(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE, "BOOKING_UNAVAILABLE", 503));
    }
}
