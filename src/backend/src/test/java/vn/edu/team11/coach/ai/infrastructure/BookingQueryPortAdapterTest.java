package vn.edu.team11.coach.ai.infrastructure;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import vn.edu.team11.coach.ai.application.OwnedBookingFactsReader.BookingAccessException;
import vn.edu.team11.coach.ai.domain.RequesterContext;
import vn.edu.team11.coach.booking.contract.BookingInputs;
import vn.edu.team11.coach.booking.contract.BookingQueryPort;
import vn.edu.team11.coach.booking.contract.BookingReadException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

class BookingQueryPortAdapterTest {
    private static final UUID PASSENGER_ID = UUID.fromString("aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaa1");

    @Test
    void mapsJourneyNullablePaymentAndSeatTicketsFromBookingQueryPort() {
        BookingQueryPort port = Mockito.mock(BookingQueryPort.class);
        BookingQueryPortAdapter adapter = new BookingQueryPortAdapter(port);
        RequesterContext requester = RequesterContext.authenticated(PASSENGER_ID, "PASSENGER");
        var journey = new BookingInputs.Journey(
                new BookingInputs.JourneyKey(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()),
                "TP.HCM - Đà Lạt",
                "Bến xe Miền Đông",
                "Bến xe Đà Lạt");
        when(port.getOwnedBookingFacts("BK-PEND-1", new BookingQueryPort.Requester(PASSENGER_ID, "PASSENGER")))
                .thenReturn(new BookingQueryPort.OwnedBookingFacts(
                        "BK-PEND-1",
                        journey,
                        OffsetDateTime.of(2026, 12, 15, 8, 0, 0, 0, ZoneOffset.ofHours(7)),
                        OffsetDateTime.of(2026, 12, 15, 14, 0, 0, 0, ZoneOffset.ofHours(7)),
                        "Pending",
                        null,
                        List.of("NotRequired"),
                        List.of("NotRequired"),
                        List.of(new BookingQueryPort.SeatFacts("A1", null))));

        var result = adapter.getOwnedBookingFacts("BK-PEND-1", requester);

        assertThat(result.bookingReference()).isEqualTo("BK-PEND-1");
        assertThat(result.routeName()).isEqualTo("TP.HCM - Đà Lạt");
        assertThat(result.fromStopName()).isEqualTo("Bến xe Miền Đông");
        assertThat(result.toStopName()).isEqualTo("Bến xe Đà Lạt");
        assertThat(result.bookingStatus()).isEqualTo("Pending");
        assertThat(result.paymentStatus()).isNull();
        assertThat(result.seats()).singleElement().satisfies(seat -> {
            assertThat(seat.seatLabel()).isEqualTo("A1");
            assertThat(seat.ticketStatus()).isNull();
        });
    }

    @Test
    void mapsBookingReadExceptionCodesAccurately() {
        BookingQueryPort port = Mockito.mock(BookingQueryPort.class);
        BookingQueryPortAdapter adapter = new BookingQueryPortAdapter(port);
        RequesterContext requester = RequesterContext.authenticated(PASSENGER_ID, "PASSENGER");

        when(port.getOwnedBookingFacts("BK-OTHER", new BookingQueryPort.Requester(PASSENGER_ID, "PASSENGER")))
                .thenThrow(new BookingReadException("BOOKING_INACCESSIBLE"));

        assertThatThrownBy(() -> adapter.getOwnedBookingFacts("BK-OTHER", requester))
                .isInstanceOfSatisfying(BookingAccessException.class,
                        ex -> assertThat(ex.reason()).isEqualTo(BookingAccessException.Reason.BOOKING_INACCESSIBLE));
    }
}
