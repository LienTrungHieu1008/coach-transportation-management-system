package vn.edu.team11.coach.booking.domain;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;

public record BookingSelection(UUID tripId, UUID fromStopId, UUID toStopId, List<Seat> seats) {
    public BookingSelection {
        if (tripId == null || fromStopId == null || toStopId == null || seats == null
                || seats.isEmpty() || seats.size() > 6) {
            throw new BookingProblem("INVALID_SELECTION");
        }
        var ids = new HashSet<UUID>();
        for (var seat : seats) {
            if (seat == null || !ids.add(seat.physicalSeatId())) {
                throw new BookingProblem("INVALID_SELECTION");
            }
        }
        seats = List.copyOf(seats);
    }

    public record Seat(UUID physicalSeatId, String travellerName) {
        public Seat {
            if (physicalSeatId == null || travellerName == null || travellerName.isBlank()) {
                throw new BookingProblem("INVALID_SELECTION");
            }
            travellerName = travellerName.strip();
        }
    }

    public String payloadHash(long expectedTotalAmountVnd) {
        if (expectedTotalAmountVnd < 0) {
            throw new BookingProblem("INVALID_REQUEST");
        }
        try {
            var bytes = new ByteArrayOutputStream();
            var data = new DataOutputStream(bytes);
            data.writeUTF(tripId.toString());
            data.writeUTF(fromStopId.toString());
            data.writeUTF(toStopId.toString());
            data.writeLong(expectedTotalAmountVnd);
            data.writeInt(seats.size());
            for (var seat : seats.stream().sorted(Comparator.comparing(Seat::physicalSeatId)).toList()) {
                data.writeUTF(seat.physicalSeatId().toString());
                byte[] name = seat.travellerName().getBytes(StandardCharsets.UTF_8);
                data.writeInt(name.length);
                data.write(name);
            }
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray()));
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Unable to hash booking request", failure);
        }
    }
}
