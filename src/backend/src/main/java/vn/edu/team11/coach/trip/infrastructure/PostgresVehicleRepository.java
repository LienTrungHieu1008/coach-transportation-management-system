package vn.edu.team11.coach.trip.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.team11.coach.trip.application.VehicleRepository;
import vn.edu.team11.coach.trip.domain.PhysicalSeat;
import vn.edu.team11.coach.trip.domain.SeatPosition;
import vn.edu.team11.coach.trip.domain.Vehicle;
import vn.edu.team11.coach.trip.domain.VehicleLayoutTemplate;
import vn.edu.team11.coach.trip.domain.VehicleTemplateCatalog;

@Repository
public class PostgresVehicleRepository implements VehicleRepository {
    private static final String SELECT_VEHICLE = """
            SELECT vehicle_id, vehicle_code, license_plate, capacity, layout_template,
                   seat_layout_id, is_active, ever_assigned_to_trip
            FROM vehicle
            WHERE vehicle_id = ?
            """;

    private static final RowMapper<PhysicalSeat> PHYSICAL_SEAT_ROW_MAPPER = (rs, rowNum) ->
            new PhysicalSeat(rs.getObject("physical_seat_id", UUID.class),
                    rs.getObject("vehicle_id", UUID.class),
                    rs.getString("seat_code"),
                    rs.getInt("deck"),
                    rs.getInt("seat_row"),
                    rs.getInt("seat_column"));

    private final JdbcTemplate jdbc;

    public PostgresVehicleRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
    public Optional<Vehicle> findById(UUID vehicleId) {
        // One statement keeps the head and seats on the same READ COMMITTED snapshot.
        return jdbc.query("""
                SELECT v.vehicle_id, v.vehicle_code, v.license_plate, v.capacity, v.layout_template,
                       v.seat_layout_id, v.is_active, v.ever_assigned_to_trip,
                       s.physical_seat_id, s.seat_code, s.deck, s.seat_row, s.seat_column
                FROM vehicle v
                LEFT JOIN physical_seat s ON s.vehicle_id = v.vehicle_id
                WHERE v.vehicle_id = ?
                ORDER BY s.deck, s.seat_row, s.seat_column, s.physical_seat_id
                """, rs -> {
            if (!rs.next()) {
                return Optional.empty();
            }
            VehicleHead head = readHead(rs);
            List<PhysicalSeat> seats = new ArrayList<>();
            do {
                if (rs.getObject("physical_seat_id", UUID.class) != null) {
                    seats.add(PHYSICAL_SEAT_ROW_MAPPER.mapRow(rs, seats.size()));
                }
            } while (rs.next());
            return assemble(head, seats);
        }, vehicleId);
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<Vehicle> findByIdForUpdate(UUID vehicleId) {
        return loadForUpdate(vehicleId);
    }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
    public List<VehicleSummary> findSummaries() {
        return jdbc.query("""
                SELECT vehicle_id, vehicle_code, license_plate, layout_template, capacity,
                       is_active, ever_assigned_to_trip
                FROM vehicle
                ORDER BY vehicle_code, vehicle_id
                """, (rs, rowNum) -> new VehicleSummary(
                rs.getObject("vehicle_id", UUID.class),
                rs.getString("vehicle_code"),
                rs.getString("license_plate"),
                rs.getString("layout_template"),
                rs.getInt("capacity"),
                rs.getBoolean("is_active"),
                rs.getBoolean("ever_assigned_to_trip")));
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public void insert(Vehicle vehicle, String vehicleType) {
        if (vehicle.hasBeenAssignedToTrip()) {
            throw new IllegalArgumentException("An already assigned Vehicle cannot be inserted");
        }
        validateCanonicalLayout(vehicle.templateCode(), vehicle.capacity(), vehicle.physicalSeats(),
                IllegalArgumentException::new);
        jdbc.update("""
                INSERT INTO vehicle (
                    vehicle_id, vehicle_code, license_plate, vehicle_type, capacity,
                    layout_template, seat_layout_id, is_active
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """,
                vehicle.vehicleId(), vehicle.vehicleCode(), vehicle.licensePlate(), vehicleType,
                vehicle.capacity(), vehicle.templateCode(), vehicle.seatLayoutId(), vehicle.active());
        insertSeats(vehicle.physicalSeats());
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean updateMetadata(UUID vehicleId, String vehicleCode, String licensePlate) {
        return jdbc.update("""
                UPDATE vehicle
                SET vehicle_code = ?, license_plate = ?
                WHERE vehicle_id = ?
                """, vehicleCode, licensePlate, vehicleId) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean updateActivation(UUID vehicleId, boolean active) {
        return jdbc.update("UPDATE vehicle SET is_active = ? WHERE vehicle_id = ?", active, vehicleId) == 1;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean replaceLayout(Vehicle vehicle, String vehicleType) {
        validateCanonicalLayout(vehicle.templateCode(), vehicle.capacity(), vehicle.physicalSeats(),
                IllegalArgumentException::new);
        Optional<Boolean> assignmentHistory = lockAssignmentHistory(vehicle.vehicleId());
        if (assignmentHistory.isEmpty()) {
            return false;
        }
        if (assignmentHistory.get()) {
            throw new IllegalStateException("Vehicle layout cannot change after Trip assignment");
        }

        jdbc.update("""
                UPDATE vehicle
                SET vehicle_type = ?, capacity = ?, layout_template = ?, seat_layout_id = ?
                WHERE vehicle_id = ?
                """, vehicleType, vehicle.capacity(), vehicle.templateCode(),
                vehicle.seatLayoutId(), vehicle.vehicleId());
        jdbc.update("DELETE FROM physical_seat WHERE vehicle_id = ?", vehicle.vehicleId());
        insertSeats(vehicle.physicalSeats());
        return true;
    }

    @Override
    @Transactional(propagation = Propagation.MANDATORY)
    public boolean delete(UUID vehicleId) {
        Optional<Boolean> assignmentHistory = lockAssignmentHistory(vehicleId);
        if (assignmentHistory.isEmpty()) {
            return false;
        }
        if (assignmentHistory.get()) {
            throw new IllegalStateException("An assigned Vehicle cannot be deleted");
        }

        jdbc.update("DELETE FROM physical_seat WHERE vehicle_id = ?", vehicleId);
        return jdbc.update("DELETE FROM vehicle WHERE vehicle_id = ?", vehicleId) == 1;
    }

    private Optional<Vehicle> loadForUpdate(UUID vehicleId) {
        // Lock the parent before taking the seat snapshot. replaceLayout takes this same lock.
        // A joined FOR UPDATE could refresh a waited-on parent while retaining stale child rows.
        List<VehicleHead> heads = jdbc.query(SELECT_VEHICLE + " FOR UPDATE",
                (rs, rowNum) -> readHead(rs),
                vehicleId);
        if (heads.isEmpty()) {
            return Optional.empty();
        }

        VehicleHead head = heads.getFirst();
        List<PhysicalSeat> seats = jdbc.query("""
                SELECT physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column
                FROM physical_seat
                WHERE vehicle_id = ?
                ORDER BY deck, seat_row, seat_column, physical_seat_id
                """, PHYSICAL_SEAT_ROW_MAPPER, vehicleId);
        return assemble(head, seats);
    }

    private static VehicleHead readHead(ResultSet rs) throws SQLException {
        return new VehicleHead(rs.getObject("vehicle_id", UUID.class),
                rs.getString("vehicle_code"), rs.getString("license_plate"),
                rs.getInt("capacity"), rs.getString("layout_template"),
                rs.getObject("seat_layout_id", UUID.class), rs.getBoolean("is_active"),
                rs.getBoolean("ever_assigned_to_trip"));
    }

    private static Optional<Vehicle> assemble(VehicleHead head, List<PhysicalSeat> seats) {
        validateCanonicalLayout(head.templateCode(), head.capacity(), seats, IllegalStateException::new);
        VehicleLayoutTemplate template = new VehicleLayoutTemplate(head.templateCode(),
                seats.stream().map(seat -> new SeatPosition(seat.seatCode(), seat.deck(),
                        seat.row(), seat.column())).toList());
        if (head.capacity() != seats.size()) {
            throw new IllegalStateException("Persisted Vehicle capacity does not match its physical seats");
        }
        return Optional.of(new Vehicle(head.vehicleId(), head.vehicleCode(), head.licensePlate(),
                template, head.seatLayoutId(), seats, head.active(), head.hasBeenAssignedToTrip()));
    }

    private Optional<Boolean> lockAssignmentHistory(UUID vehicleId) {
        List<Boolean> assignmentHistory = jdbc.query("""
                SELECT ever_assigned_to_trip
                FROM vehicle
                WHERE vehicle_id = ?
                FOR UPDATE
                """, (rs, rowNum) -> rs.getBoolean("ever_assigned_to_trip"), vehicleId);
        return assignmentHistory.stream().findFirst();
    }

    private void insertSeats(List<PhysicalSeat> seats) {
        jdbc.batchUpdate("""
                INSERT INTO physical_seat (
                    physical_seat_id, vehicle_id, seat_code, deck, seat_row, seat_column
                ) VALUES (?, ?, ?, ?, ?, ?)
                """, seats, seats.size(), (statement, seat) -> {
            statement.setObject(1, seat.physicalSeatId());
            statement.setObject(2, seat.vehicleId());
            statement.setString(3, seat.seatCode());
            statement.setInt(4, seat.deck());
            statement.setInt(5, seat.row());
            statement.setInt(6, seat.column());
        });
    }

    private static void validateCanonicalLayout(String templateCode, int capacity, List<PhysicalSeat> seats,
                                                java.util.function.Function<String, RuntimeException> exception) {
        Optional<VehicleLayoutTemplate> canonical = VehicleTemplateCatalog.findByCode(templateCode);
        if (canonical.isEmpty()) {
            return;
        }

        VehicleLayoutTemplate expected = canonical.get();
        Set<SeatPosition> actualPositions = seats.stream()
                .map(seat -> new SeatPosition(seat.seatCode(), seat.deck(), seat.row(), seat.column()))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
        if (capacity != expected.capacity()
                || seats.size() != expected.capacity()
                || actualPositions.size() != expected.capacity()
                || !actualPositions.equals(Set.copyOf(expected.seatPositions()))) {
            throw exception.apply("Vehicle layout does not match canonical template " + templateCode);
        }
    }

    private record VehicleHead(UUID vehicleId, String vehicleCode, String licensePlate, int capacity,
                               String templateCode, UUID seatLayoutId, boolean active,
                               boolean hasBeenAssignedToTrip) { }
}
