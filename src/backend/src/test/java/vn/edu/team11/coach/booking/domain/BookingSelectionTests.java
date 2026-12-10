package vn.edu.team11.coach.booking.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BookingSelectionTests {
    private final UUID trip = UUID.randomUUID();
    private final UUID from = UUID.randomUUID();
    private final UUID to = UUID.randomUUID();
    private final UUID seat = UUID.randomUUID();

    @Test
    void normalizesNamesAndCopiesSelectionWithoutChangingInput() {
        var input = new ArrayList<>(List.of(new BookingSelection.Seat(seat, "  Nguyễn Văn Huy  ")));
        var selection = new BookingSelection(trip, from, to, input);
        input.clear();
        assertThat(selection.seats()).containsExactly(new BookingSelection.Seat(seat, "Nguyễn Văn Huy"));
        assertThatThrownBy(() -> selection.seats().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsEmptyTooManyRepeatedAndUnnamedSeats() {
        assertThatThrownBy(() -> new BookingSelection(trip, from, to, List.of()))
                .isInstanceOf(BookingProblem.class);
        var seven = java.util.stream.IntStream.range(0, 7)
                .mapToObj(i -> new BookingSelection.Seat(UUID.randomUUID(), "Traveller")).toList();
        assertThatThrownBy(() -> new BookingSelection(trip, from, to, seven)).isInstanceOf(BookingProblem.class);
        assertThatThrownBy(() -> new BookingSelection(trip, from, to,
                List.of(new BookingSelection.Seat(seat, "One"), new BookingSelection.Seat(seat, "Two"))))
                .isInstanceOf(BookingProblem.class);
        assertThatThrownBy(() -> new BookingSelection.Seat(seat, " \t ")).isInstanceOf(BookingProblem.class);
    }

    @Test
    void payloadHashIgnoresSeatOrderButBindsNamesSegmentAndReviewedPrice() {
        var second = new BookingSelection.Seat(UUID.randomUUID(), "Linh");
        var first = new BookingSelection.Seat(seat, " Huy ");
        var a = new BookingSelection(trip, from, to, List.of(first, second));
        var b = new BookingSelection(trip, from, to, List.of(second, first));
        assertThat(a.payloadHash(500000)).hasSize(64).isEqualTo(b.payloadHash(500000));
        assertThat(a.payloadHash(500000)).isNotEqualTo(b.payloadHash(500001));
        assertThat(a.payloadHash(500000)).isNotEqualTo(new BookingSelection(trip, from, to,
                List.of(new BookingSelection.Seat(seat, "Other"), second)).payloadHash(500000));
        assertThat(a.payloadHash(500000)).isNotEqualTo(new BookingSelection(trip, to, from,
                List.of(first, second)).payloadHash(500000));
        assertThatThrownBy(() -> a.payloadHash(-1)).isInstanceOf(BookingProblem.class);
    }
}
