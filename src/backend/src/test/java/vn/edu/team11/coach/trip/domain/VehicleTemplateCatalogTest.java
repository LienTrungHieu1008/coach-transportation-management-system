package vn.edu.team11.coach.trip.domain;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VehicleTemplateCatalogTest {
    @Test
    void catalogContainsAllFixtureTemplatesWithExpectedCapacities() {
        assertThat(VehicleTemplateCatalog.templates())
                .extracting(VehicleLayoutTemplate::templateCode)
                .containsExactly("SEATED_29", "SEATED_45", "LIMO_16", "SLEEPER_34");
        assertThat(VehicleTemplateCatalog.templates())
                .extracting(VehicleLayoutTemplate::capacity)
                .containsExactly(29, 45, 16, 34);
        assertThat(VehicleTemplateCatalog.findByCode("LIMO_16"))
                .contains(VehicleTemplateCatalog.templates().get(2));
        assertThat(VehicleTemplateCatalog.findByCode("UNKNOWN")).isEmpty();
    }

    @Test
    void seated29PositionsMatchFixture() {
        assertThat(VehicleTemplateCatalog.findByCode("SEATED_29").orElseThrow().seatPositions())
                .containsExactlyElementsOf(seatedExpected(6));
    }

    @Test
    void seated45PositionsMatchFixture() {
        assertThat(VehicleTemplateCatalog.findByCode("SEATED_45").orElseThrow().seatPositions())
                .containsExactlyElementsOf(seatedExpected(10));
    }

    @Test
    void limousinePositionsMatchFixture() {
        List<SeatPosition> expected = new ArrayList<>();
        appendExpectedRows(expected, "S", 0, List.of(
                List.of(0, 2, 3), List.of(0, 2, 3), List.of(0, 2, 3),
                List.of(0, 2, 3), List.of(0, 1, 2, 3)));
        assertThat(VehicleTemplateCatalog.findByCode("LIMO_16").orElseThrow().seatPositions())
                .containsExactlyElementsOf(expected);
    }

    @Test
    void sleeperPositionsMatchFixtureWithSeventeenBerthsPerDeck() {
        List<SeatPosition> expected = new ArrayList<>();
        List<List<Integer>> rowColumns = List.of(
                List.of(0, 2, 4), List.of(0, 2, 4), List.of(0, 2, 4),
                List.of(0, 2, 4), List.of(0, 2, 4), List.of(0, 4));
        appendExpectedRows(expected, "L", 0, rowColumns);
        appendExpectedRows(expected, "U", 1, rowColumns);

        var sleeper = VehicleTemplateCatalog.findByCode("SLEEPER_34").orElseThrow();
        assertThat(sleeper.seatPositions()).containsExactlyElementsOf(expected);
        assertThat(sleeper.seatPositions()).filteredOn(seat -> seat.deck() == 0).hasSize(17);
        assertThat(sleeper.seatPositions()).filteredOn(seat -> seat.deck() == 1).hasSize(17);
    }

    @Test
    void layoutsAreImmutableAndRejectDuplicateCodesOrDeckCoordinates() {
        List<SeatPosition> source = new ArrayList<>(List.of(new SeatPosition("S01", 0, 0, 0)));
        VehicleLayoutTemplate template = new VehicleLayoutTemplate("TEST", source);
        source.clear();
        assertThat(template.seatPositions()).containsExactly(new SeatPosition("S01", 0, 0, 0));
        assertThatThrownBy(() -> template.seatPositions().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> new VehicleLayoutTemplate("DUPLICATE_CODE", List.of(
                new SeatPosition("S01", 0, 0, 0),
                new SeatPosition("S01", 1, 0, 0))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new VehicleLayoutTemplate("DUPLICATE_POSITION", List.of(
                new SeatPosition("S01", 0, 0, 0),
                new SeatPosition("S02", 0, 0, 0))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static List<SeatPosition> seatedExpected(int lastRow) {
        List<List<Integer>> rowColumns = new ArrayList<>();
        for (int row = 0; row < lastRow; row++) {
            rowColumns.add(List.of(0, 1, 3, 4));
        }
        rowColumns.add(List.of(0, 1, 2, 3, 4));

        List<SeatPosition> expected = new ArrayList<>();
        appendExpectedRows(expected, "S", 0, rowColumns);
        return expected;
    }

    private static void appendExpectedRows(List<SeatPosition> positions, String prefix, int deck,
                                           List<List<Integer>> rowColumns) {
        int seatNumber = 1;
        for (int row = 0; row < rowColumns.size(); row++) {
            for (int column : rowColumns.get(row)) {
                positions.add(new SeatPosition(seatCode(prefix, seatNumber), deck, row, column));
                seatNumber++;
            }
        }
    }

    private static String seatCode(String prefix, int seatNumber) {
        return prefix + (seatNumber < 10 ? "0" : "") + seatNumber;
    }
}
