package vn.edu.team11.coach.trip.infrastructure;

import java.util.List;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.team11.coach.trip.application.VehicleTypeRepository;
import vn.edu.team11.coach.trip.contract.TripQueryErrorCode;
import vn.edu.team11.coach.trip.contract.TripQueryException;

@Repository
public class PostgresVehicleTypeRepository implements VehicleTypeRepository {
    private final JdbcTemplate jdbc;
    public PostgresVehicleTypeRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @Override
    @Transactional(readOnly = true, propagation = Propagation.MANDATORY)
    public List<String> findSupportedTypes() {
        try {
            return jdbc.queryForList("""
                    SELECT DISTINCT btrim(vehicle_type) AS vehicle_type FROM vehicle
                    WHERE is_active = TRUE AND vehicle_type IS NOT NULL
                      AND char_length(btrim(vehicle_type)) > 0
                    ORDER BY vehicle_type
                    """, String.class);
        } catch (DataAccessException failure) {
            throw new TripQueryException(TripQueryErrorCode.TRIP_DATA_UNAVAILABLE,
                    "Unable to retrieve vehicle types", failure);
        }
    }
}
