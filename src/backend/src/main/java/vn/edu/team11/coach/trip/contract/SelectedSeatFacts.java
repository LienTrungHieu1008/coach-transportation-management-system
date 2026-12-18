package vn.edu.team11.coach.trip.contract;

import java.util.Objects;
import java.util.UUID;

public record SelectedSeatFacts(UUID physicalSeatId, String label) {
    public SelectedSeatFacts {
        Objects.requireNonNull(physicalSeatId);
        Objects.requireNonNull(label);
        if (label.isBlank()) {
            throw new IllegalArgumentException("Selected seat label is blank");
        }
    }
}
