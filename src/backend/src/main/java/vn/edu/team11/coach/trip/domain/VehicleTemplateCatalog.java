package vn.edu.team11.coach.trip.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

public final class VehicleTemplateCatalog {
    private static final List<VehicleLayoutTemplate> TEMPLATES = List.of(
            template("SEATED_29", 29, seatedPositions(6)),
            template("SEATED_45", 45, seatedPositions(10)),
            template("LIMO_16", 16, limousinePositions()),
            template("SLEEPER_34", 34, sleeperPositions())
    );

    private static final Map<String, VehicleLayoutTemplate> TEMPLATES_BY_CODE = TEMPLATES.stream()
            .collect(Collectors.toUnmodifiableMap(VehicleLayoutTemplate::templateCode, template -> template));

    private VehicleTemplateCatalog() { }

    public static List<VehicleLayoutTemplate> templates() {
        return TEMPLATES;
    }

    public static Optional<VehicleLayoutTemplate> findByCode(String templateCode) {
        return templateCode == null ? Optional.empty() : Optional.ofNullable(TEMPLATES_BY_CODE.get(templateCode));
    }

    private static VehicleLayoutTemplate template(String code, int expectedCapacity, List<SeatPosition> positions) {
        VehicleLayoutTemplate template = new VehicleLayoutTemplate(code, positions);
        if (template.capacity() != expectedCapacity) {
            throw new IllegalStateException("Unexpected capacity for vehicle template " + code);
        }
        return template;
    }

    private static List<SeatPosition> seatedPositions(int lastRow) {
        List<SeatPosition> positions = new ArrayList<>();
        int seatNumber = 1;
        for (int row = 0; row <= lastRow; row++) {
            int[] columns = row == lastRow
                    ? new int[] {0, 1, 2, 3, 4}
                    : new int[] {0, 1, 3, 4};
            seatNumber = appendRow(positions, "S", seatNumber, 0, row, columns);
        }
        return positions;
    }

    private static List<SeatPosition> limousinePositions() {
        List<SeatPosition> positions = new ArrayList<>();
        int seatNumber = 1;
        for (int row = 0; row <= 4; row++) {
            int[] columns = row == 4
                    ? new int[] {0, 1, 2, 3}
                    : new int[] {0, 2, 3};
            seatNumber = appendRow(positions, "S", seatNumber, 0, row, columns);
        }
        return positions;
    }

    private static List<SeatPosition> sleeperPositions() {
        List<SeatPosition> positions = new ArrayList<>();
        for (int deck = 0; deck <= 1; deck++) {
            String prefix = deck == 0 ? "L" : "U";
            int seatNumber = 1;
            for (int row = 0; row <= 5; row++) {
                int[] columns = row == 5
                        ? new int[] {0, 4}
                        : new int[] {0, 2, 4};
                seatNumber = appendRow(positions, prefix, seatNumber, deck, row, columns);
            }
        }
        return positions;
    }

    private static int appendRow(List<SeatPosition> positions, String prefix, int seatNumber,
                                 int deck, int row, int[] columns) {
        for (int column : columns) {
            positions.add(new SeatPosition(seatCode(prefix, seatNumber), deck, row, column));
            seatNumber++;
        }
        return seatNumber;
    }

    private static String seatCode(String prefix, int seatNumber) {
        return prefix + (seatNumber < 10 ? "0" : "") + seatNumber;
    }
}
