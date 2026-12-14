package vn.edu.team11.coach.trip.infrastructure;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;
import org.springframework.jdbc.core.PreparedStatementSetter;
import org.springframework.jdbc.core.ResultSetExtractor;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import vn.edu.team11.coach.trip.application.VehicleRepository;
import vn.edu.team11.coach.trip.domain.PhysicalSeat;
import vn.edu.team11.coach.trip.domain.SeatPosition;
import vn.edu.team11.coach.trip.domain.Vehicle;
import vn.edu.team11.coach.trip.domain.VehicleLayoutTemplate;
import vn.edu.team11.coach.trip.domain.VehicleTemplateCatalog;

@SpringBootTest
class PostgresVehicleRepositoryIT {
        private static final String PERSISTED_VEHICLE_TYPE = "UNMAPPED-VEHICLE-TYPE";

        @Autowired
        private VehicleRepository repository;

        @Autowired
        private JdbcTemplate jdbc;

        @Autowired
        private PlatformTransactionManager transactionManager;

        @Autowired
        private DataSource dataSource;

        static Stream<VehicleLayoutTemplate> supportedLayouts() {
                return VehicleTemplateCatalog.templates().stream();
        }

        @Test
        void missingVehicleReturnsEmptyForBothReadPaths() {
                UUID missingId = UUID.randomUUID();
                assertThat(inTransaction(() -> repository.findById(missingId))).isEmpty();
                assertThat(inTransaction(() -> repository.findByIdForUpdate(missingId))).isEmpty();
        }

        @Test
        void vehicleWithoutSeatsStillFailsCanonicalValidation() {
                Vehicle vehicle = insertVehicle(supportedTemplate("LIMO_16"));
                try {
                        jdbc.update("DELETE FROM physical_seat WHERE vehicle_id = ?", vehicle.vehicleId());
                        assertThatThrownBy(() -> inTransaction(() -> repository.findById(vehicle.vehicleId())))
                                        .isInstanceOf(InvalidDataAccessApiUsageException.class)
                                        .hasRootCauseInstanceOf(IllegalStateException.class)
                                        .hasMessageContaining("canonical template");
                } finally {
                        deleteUnassigned(vehicle.vehicleId());
                }
        }

        @Test
        void readRemainsConsistentWhenLayoutReplacementCommitsAfterFirstStatement() {
                Vehicle original = insertVehicle(supportedTemplate("LIMO_16"));
                Vehicle replacement = original.changeTemplate(supportedTemplate("SLEEPER_34"));
                var replaced = new java.util.concurrent.atomic.AtomicBoolean();
                JdbcTemplate interleavedJdbc = new JdbcTemplate(dataSource) {
                        @Override
                        public <T> T query(PreparedStatementCreator creator, PreparedStatementSetter setter,
                                        ResultSetExtractor<T> extractor) {
                                T result = super.query(creator, setter, extractor);
                                if (replaced.compareAndSet(false, true)) {
                                        // Commit on a separate connection after the first read statement.
                                        TransactionTemplate writer = new TransactionTemplate(transactionManager);
                                        writer.setPropagationBehavior(TransactionTemplate.PROPAGATION_REQUIRES_NEW);
                                        writer.executeWithoutResult(status -> assertThat(repository.replaceLayout(
                                                        replacement, PERSISTED_VEHICLE_TYPE)).isTrue());
                                }
                                return result;
                        }
                };
                try {
                        PostgresVehicleRepository reader = new PostgresVehicleRepository(interleavedJdbc);
                        Vehicle loaded = inTransaction(() -> {
                                assertThat(jdbc.queryForObject("SHOW transaction_isolation", String.class))
                                                .isEqualTo("read committed");
                                return reader.findById(original.vehicleId()).orElseThrow();
                        });

                        assertThat(replaced).isTrue();
                        assertThat(loaded).isEqualTo(original);
                        assertThat(inTransaction(() -> repository.findById(original.vehicleId()).orElseThrow()))
                                        .isEqualTo(replacement);
                } finally {
                        deleteUnassigned(original.vehicleId());
                }
        }

        @ParameterizedTest
        @MethodSource("supportedLayouts")
        void insertsAndReadsEachSupportedLayoutAndListsSeatlessSummary(VehicleLayoutTemplate template) {
                Vehicle vehicle = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                "PLATE-" + UUID.randomUUID(), template);
                try {
                        inTransaction(() -> repository.insert(vehicle, PERSISTED_VEHICLE_TYPE));

                        Vehicle loaded = inTransaction(() -> repository.findById(vehicle.vehicleId()).orElseThrow());
                        Vehicle locked = inTransaction(
                                        () -> repository.findByIdForUpdate(vehicle.vehicleId()).orElseThrow());
                        var summary = inTransaction(() -> repository.findSummaries().stream()
                                        .filter(item -> item.vehicleId().equals(vehicle.vehicleId())).findFirst()
                                        .orElseThrow());

                        assertThat(loaded).isEqualTo(vehicle);
                        assertThat(locked).isEqualTo(vehicle);
                        assertThat(summary).isEqualTo(new VehicleRepository.VehicleSummary(
                                        vehicle.vehicleId(), vehicle.vehicleCode(), vehicle.licensePlate(),
                                        template.templateCode(), template.capacity(), true, false));
                        assertThat(jdbc.queryForObject("SELECT vehicle_type FROM vehicle WHERE vehicle_id = ?",
                                        String.class, vehicle.vehicleId())).isEqualTo(PERSISTED_VEHICLE_TYPE);
                } finally {
                        deleteUnassigned(vehicle.vehicleId());
                }
        }

        @Test
        void generatedPhysicalSeatIdsAreUniqueAcrossVehicles() {
                Vehicle first = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                "PLATE-" + UUID.randomUUID(), supportedTemplate("SEATED_29"));
                Vehicle second = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                "PLATE-" + UUID.randomUUID(), supportedTemplate("SEATED_29"));
                try {
                        inTransaction(() -> repository.insert(first, PERSISTED_VEHICLE_TYPE));
                        inTransaction(() -> repository.insert(second, PERSISTED_VEHICLE_TYPE));

                        assertThat(first.physicalSeats()).extracting(PhysicalSeat::physicalSeatId)
                                        .doesNotContainAnyElementsOf(second.physicalSeats().stream()
                                                        .map(PhysicalSeat::physicalSeatId).toList());
                        assertThat(jdbc.queryForObject("""
                                        SELECT COUNT(DISTINCT physical_seat_id)
                                        FROM physical_seat
                                        WHERE vehicle_id IN (?, ?)
                                        """, Integer.class, first.vehicleId(), second.vehicleId())).isEqualTo(58);
                } finally {
                        deleteUnassigned(first.vehicleId());
                        deleteUnassigned(second.vehicleId());
                }
        }

        @Test
        void failedSeatInsertRollsBackVehicleAndAllSeatRows() {
                Vehicle existing = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                "PLATE-" + UUID.randomUUID(), supportedTemplate("SEATED_29"));
                Vehicle candidate = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                "PLATE-" + UUID.randomUUID(), supportedTemplate("SEATED_29"));
                try {
                        inTransaction(() -> repository.insert(existing, PERSISTED_VEHICLE_TYPE));
                        List<PhysicalSeat> duplicateSeatIds = new ArrayList<>(candidate.physicalSeats());
                        PhysicalSeat candidateSeat = duplicateSeatIds.getFirst();
                        PhysicalSeat existingSeat = existing.physicalSeats().getFirst();
                        duplicateSeatIds.set(0, new PhysicalSeat(existingSeat.physicalSeatId(), candidate.vehicleId(),
                                        candidateSeat.seatCode(), candidateSeat.deck(), candidateSeat.row(),
                                        candidateSeat.column()));
                        Vehicle invalidCandidate = new Vehicle(candidate.vehicleId(), candidate.vehicleCode(),
                                        candidate.licensePlate(), candidate.template(), candidate.seatLayoutId(),
                                        duplicateSeatIds, candidate.active(), candidate.hasBeenAssignedToTrip());

                        assertThatThrownBy(() -> inTransaction(
                                        () -> repository.insert(invalidCandidate, PERSISTED_VEHICLE_TYPE)))
                                        .isInstanceOf(DataIntegrityViolationException.class);

                        assertThat(countVehicle(candidate.vehicleId())).isZero();
                        assertThat(countSeats(candidate.vehicleId())).isZero();
                        assertThat(countSeats(existing.vehicleId())).isEqualTo(existing.capacity());
                } finally {
                        deleteUnassigned(existing.vehicleId());
                        deleteUnassigned(candidate.vehicleId());
                }
        }

        @Test
        void rejectsNoncanonicalAggregatesOnInsertAndLayoutReplacement() {
                VehicleLayoutTemplate seated29 = supportedTemplate("SEATED_29");
                VehicleLayoutTemplate wrongCapacity = new VehicleLayoutTemplate(
                                seated29.templateCode(), seated29.seatPositions().subList(1, seated29.capacity()));
                Vehicle invalidInsert = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                "PLATE-" + UUID.randomUUID(), wrongCapacity);

                assertThatThrownBy(() -> inTransaction(
                                () -> repository.insert(invalidInsert, PERSISTED_VEHICLE_TYPE)))
                                .isInstanceOf(InvalidDataAccessApiUsageException.class)
                                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                                .hasMessageContaining("canonical template");
                assertThat(countVehicle(invalidInsert.vehicleId())).isZero();

                Vehicle original = insertVehicle(supportedTemplate("LIMO_16"));
                VehicleLayoutTemplate seated45 = supportedTemplate("SEATED_45");
                Vehicle invalidReplacement = Vehicle.create(original.vehicleId(), original.vehicleCode(),
                                original.licensePlate(), withAlteredFirstPosition(seated45));
                List<UUID> originalSeatIds = original.physicalSeats().stream()
                                .map(PhysicalSeat::physicalSeatId).toList();
                try {
                        assertThatThrownBy(() -> inTransaction(
                                        () -> repository.replaceLayout(invalidReplacement, "MUST-NOT-BE-WRITTEN")))
                                        .isInstanceOf(InvalidDataAccessApiUsageException.class)
                                        .hasRootCauseInstanceOf(IllegalArgumentException.class)
                                        .hasMessageContaining("canonical template");

                        Vehicle unchanged = inTransaction(
                                        () -> repository.findById(original.vehicleId()).orElseThrow());
                        assertThat(unchanged.templateCode()).isEqualTo("LIMO_16");
                        assertThat(unchanged.physicalSeats()).extracting(PhysicalSeat::physicalSeatId)
                                        .containsExactlyElementsOf(originalSeatIds);
                        assertThat(vehicleType(original.vehicleId())).isEqualTo(PERSISTED_VEHICLE_TYPE);
                } finally {
                        deleteUnassigned(original.vehicleId());
                }
        }

        @Test
        void rejectsPersistedCanonicalCapacityMismatch() {
                Vehicle vehicle = insertVehicle(supportedTemplate("SEATED_29"));
                try {
                        jdbc.update("UPDATE vehicle SET capacity = ? WHERE vehicle_id = ?",
                                        vehicle.capacity() - 1, vehicle.vehicleId());

                        assertThatThrownBy(() -> inTransaction(
                                        () -> repository.findById(vehicle.vehicleId()).orElseThrow()))
                                        .isInstanceOf(InvalidDataAccessApiUsageException.class)
                                        .hasRootCauseInstanceOf(IllegalStateException.class)
                                        .hasMessageContaining("canonical template");
                } finally {
                        deleteUnassigned(vehicle.vehicleId());
                }
        }

        @Test
        void rejectsPersistedCanonicalSeatLabelAndCoordinateMismatch() {
                Vehicle vehicle = insertVehicle(supportedTemplate("SEATED_29"));
                try {
                        PhysicalSeat seat = vehicle.physicalSeats().getFirst();
                        jdbc.update("""
                                        UPDATE physical_seat
                                        SET seat_code = 'BROKEN', seat_row = 99, seat_column = 99
                                        WHERE physical_seat_id = ?
                                        """, seat.physicalSeatId());

                        assertThatThrownBy(() -> inTransaction(
                                        () -> repository.findById(vehicle.vehicleId()).orElseThrow()))
                                        .isInstanceOf(InvalidDataAccessApiUsageException.class)
                                        .hasRootCauseInstanceOf(IllegalStateException.class)
                                        .hasMessageContaining("canonical template");
                } finally {
                        deleteUnassigned(vehicle.vehicleId());
                }
        }

        @Test
        void metadataUpdatePreservesPhysicalSeatIdentities() {
                Vehicle vehicle = insertVehicle(supportedTemplate("LIMO_16"));
                List<UUID> seatIds = vehicle.physicalSeats().stream()
                                .map(PhysicalSeat::physicalSeatId).toList();

                String newVehicleCode = "RENAMED-" + UUID.randomUUID();
                String newLicensePlate = "NEW-" + UUID.randomUUID();

                try {
                        assertThat(inTransaction(() -> repository.updateMetadata(
                                        vehicle.vehicleId(), newVehicleCode, newLicensePlate))).isTrue();

                        Vehicle updated = inTransaction(() -> repository.findById(vehicle.vehicleId()).orElseThrow());

                        assertThat(updated.vehicleCode()).isEqualTo(newVehicleCode);
                        assertThat(updated.licensePlate()).isEqualTo(newLicensePlate);
                        assertThat(updated.physicalSeats())
                                        .extracting(PhysicalSeat::physicalSeatId)
                                        .containsExactlyElementsOf(seatIds);
                        assertThat(updated.seatLayoutId()).isEqualTo(vehicle.seatLayoutId());
                        assertThat(updated.template()).isEqualTo(vehicle.template());
                } finally {
                        deleteUnassigned(vehicle.vehicleId());
                }
        }

        @Test
        @Transactional(propagation = Propagation.NOT_SUPPORTED)
        void assignedVehicleAllowsMetadataUpdateWithoutChangingLayoutOrAssignmentHistory() {
                String schema = isolatedSchema("ctms22_vehicle_metadata_");
                UUID vehicleId = UUID.randomUUID();

                Vehicle vehicle = Vehicle.create(vehicleId,
                                "BUS-" + UUID.randomUUID(),
                                "PLATE-" + UUID.randomUUID(),
                                supportedTemplate("LIMO_16"));

                List<UUID> originalSeatIds = vehicle.physicalSeats().stream()
                                .map(PhysicalSeat::physicalSeatId)
                                .toList();

                String newVehicleCode = "RENAMED-" + UUID.randomUUID();
                String newLicensePlate = "NEW-" + UUID.randomUUID();

                try {
                        Flyway.configure()
                                        .dataSource(dataSource)
                                        .schemas(schema)
                                        .defaultSchema(schema)
                                        .load()
                                        .migrate();

                        TransactionTemplate transactions = new TransactionTemplate(transactionManager);

                        // Insert Vehicle and assign it to a real Trip.
                        transactions.executeWithoutResult(status -> {
                                useSchema(schema);
                                repository.insert(vehicle, PERSISTED_VEHICLE_TYPE);
                                assignToTrip(vehicleId);
                        });

                        // Update metadata in a separate committed transaction.
                        transactions.executeWithoutResult(status -> {
                                useSchema(schema);

                                assertThat(repository.updateMetadata(
                                                vehicleId, newVehicleCode, newLicensePlate)).isTrue();
                        });

                        // Read the committed Vehicle in another transaction.
                        Vehicle updated = transactions.execute(status -> {
                                useSchema(schema);
                                return repository.findById(vehicleId).orElseThrow();
                        });

                        assertThat(updated.vehicleCode()).isEqualTo(newVehicleCode);
                        assertThat(updated.licensePlate()).isEqualTo(newLicensePlate);

                        assertThat(updated.hasBeenAssignedToTrip()).isTrue();
                        assertThat(updated.seatLayoutId()).isEqualTo(vehicle.seatLayoutId());
                        assertThat(updated.template()).isEqualTo(vehicle.template());

                        assertThat(updated.physicalSeats())
                                        .extracting(PhysicalSeat::physicalSeatId)
                                        .containsExactlyElementsOf(originalSeatIds);

                        assertThat(jdbc.queryForObject(
                                        "SELECT ever_assigned_to_trip FROM " + schema
                                                        + ".vehicle WHERE vehicle_id = ?",
                                        Boolean.class, vehicleId)).isTrue();

                } finally {
                        jdbc.execute("DROP SCHEMA IF EXISTS " + schema + " CASCADE");
                }
        }

        private String isolatedSchema(String prefix) {
                return prefix + UUID.randomUUID().toString().replace("-", "");
        }

        private void useSchema(String schema) {
                jdbc.execute("SET LOCAL search_path TO " + schema);
        }

        @Test
        void replacesLayoutBeforeAssignmentWithNewSeatIdentities() {
                Vehicle vehicle = insertVehicle(supportedTemplate("LIMO_16"));
                Vehicle replacement = vehicle.changeTemplate(supportedTemplate("SLEEPER_34"));
                try {
                        assertThat(inTransaction(() -> repository.replaceLayout(replacement, "UPDATED-UNMAPPED-TYPE")))
                                        .isTrue();

                        Vehicle updated = inTransaction(() -> repository.findById(vehicle.vehicleId()).orElseThrow());
                        assertThat(updated.templateCode()).isEqualTo("SLEEPER_34");
                        assertThat(updated.capacity()).isEqualTo(34);
                        assertThat(updated.seatLayoutId()).isEqualTo(replacement.seatLayoutId());
                        assertThat(vehicleType(vehicle.vehicleId())).isEqualTo("UPDATED-UNMAPPED-TYPE");
                        assertThat(updated.physicalSeats()).extracting(PhysicalSeat::physicalSeatId)
                                        .containsExactlyElementsOf(replacement.physicalSeats().stream()
                                                        .map(PhysicalSeat::physicalSeatId).toList())
                                        .doesNotContainAnyElementsOf(vehicle.physicalSeats().stream()
                                                        .map(PhysicalSeat::physicalSeatId).toList());
                } finally {
                        deleteUnassigned(vehicle.vehicleId());
                }
        }

        @Test
        void assignedVehicleRejectsLayoutReplacementAndPersistsActivationChanges() {
                Vehicle vehicle = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                "PLATE-" + UUID.randomUUID(), supportedTemplate("SEATED_29"));
                Vehicle replacement = vehicle.changeTemplate(supportedTemplate("SEATED_45"));

                inTransaction(status -> {
                        repository.insert(vehicle, PERSISTED_VEHICLE_TYPE);
                        assignToTrip(vehicle.vehicleId());

                        assertThatThrownBy(() -> repository.replaceLayout(replacement, "UNUSED-TYPE"))
                                        .isInstanceOf(InvalidDataAccessApiUsageException.class)
                                        .hasRootCauseInstanceOf(IllegalStateException.class)
                                        .hasMessageContaining("after Trip assignment");
                        assertThat(repository.updateActivation(vehicle.vehicleId(), false)).isTrue();
                        assertThat(repository.findById(vehicle.vehicleId()).orElseThrow().active()).isFalse();
                        assertThat(repository.updateActivation(vehicle.vehicleId(), true)).isTrue();

                        Vehicle loaded = repository.findById(vehicle.vehicleId()).orElseThrow();
                        assertThat(loaded.hasBeenAssignedToTrip()).isTrue();
                        assertThat(loaded.active()).isTrue();
                        assertThat(loaded.physicalSeats()).extracting(PhysicalSeat::physicalSeatId)
                                        .containsExactlyElementsOf(vehicle.physicalSeats().stream()
                                                        .map(PhysicalSeat::physicalSeatId).toList());
                        status.setRollbackOnly();
                });
        }

        @Test
        void failedLayoutReplacementRollsBackTypeLayoutIdAndOriginalSeatIds() {
                Vehicle original = insertVehicle(supportedTemplate("LIMO_16"));
                Vehicle idOwner = insertVehicle(supportedTemplate("SEATED_29"));
                Vehicle replacement = original.changeTemplate(supportedTemplate("SEATED_29"));
                List<PhysicalSeat> replacementSeats = new ArrayList<>(replacement.physicalSeats());
                PhysicalSeat replacementSeat = replacementSeats.getFirst();
                PhysicalSeat occupiedSeat = idOwner.physicalSeats().getFirst();
                replacementSeats.set(0, new PhysicalSeat(occupiedSeat.physicalSeatId(), original.vehicleId(),
                                replacementSeat.seatCode(), replacementSeat.deck(), replacementSeat.row(),
                                replacementSeat.column()));
                Vehicle conflictingReplacement = new Vehicle(replacement.vehicleId(), replacement.vehicleCode(),
                                replacement.licensePlate(), replacement.template(), replacement.seatLayoutId(),
                                replacementSeats, replacement.active(), replacement.hasBeenAssignedToTrip());
                List<UUID> originalSeatIds = original.physicalSeats().stream()
                                .map(PhysicalSeat::physicalSeatId).toList();

                try {
                        assertThatThrownBy(() -> inTransaction(
                                        () -> repository.replaceLayout(conflictingReplacement, "REPLACEMENT-TYPE")))
                                        .isInstanceOf(DataIntegrityViolationException.class);

                        Vehicle unchanged = inTransaction(
                                        () -> repository.findById(original.vehicleId()).orElseThrow());
                        assertThat(vehicleType(original.vehicleId())).isEqualTo(PERSISTED_VEHICLE_TYPE);
                        assertThat(unchanged.templateCode()).isEqualTo("LIMO_16");
                        assertThat(unchanged.seatLayoutId()).isEqualTo(original.seatLayoutId());
                        assertThat(unchanged.physicalSeats()).extracting(PhysicalSeat::physicalSeatId)
                                        .containsExactlyElementsOf(originalSeatIds);
                } finally {
                        deleteUnassigned(original.vehicleId());
                        deleteUnassigned(idOwner.vehicleId());
                }
        }

        @Test
        void duplicateLicensePlateIsRejectedByPostgresConstraint() {
                Vehicle first = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                "SHARED-" + UUID.randomUUID(), supportedTemplate("SEATED_29"));
                Vehicle duplicate = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                first.licensePlate(), supportedTemplate("SEATED_29"));
                try {
                        inTransaction(() -> repository.insert(first, PERSISTED_VEHICLE_TYPE));

                        assertThatThrownBy(() -> inTransaction(
                                        () -> repository.insert(duplicate, PERSISTED_VEHICLE_TYPE)))
                                        .isInstanceOf(DataIntegrityViolationException.class);
                        assertThat(countVehicle(duplicate.vehicleId())).isZero();
                        assertThat(countSeats(duplicate.vehicleId())).isZero();
                } finally {
                        deleteUnassigned(first.vehicleId());
                }
        }

        @Test
        void insertionRejectsVehicleAggregateWithHistoricalAssignment() {
                Vehicle assigned = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                "PLATE-" + UUID.randomUUID(), supportedTemplate("SEATED_29")).markAssignedToTrip();

                assertThatThrownBy(() -> inTransaction(
                                () -> repository.insert(assigned, PERSISTED_VEHICLE_TYPE)))
                                .isInstanceOf(InvalidDataAccessApiUsageException.class)
                                .hasRootCauseInstanceOf(IllegalArgumentException.class)
                                .hasMessageContaining("already assigned");
                assertThat(countVehicle(assigned.vehicleId())).isZero();
                assertThat(countSeats(assigned.vehicleId())).isZero();
        }

        @Test
        void unassignedVehicleCanBeDeletedWithSeatsAndAssignedVehicleCannot() {
                Vehicle unassigned = insertVehicle(supportedTemplate("SEATED_29"));
                try {
                        assertThat(inTransaction(() -> repository.delete(unassigned.vehicleId()))).isTrue();
                        assertThat(countVehicle(unassigned.vehicleId())).isZero();
                        assertThat(countSeats(unassigned.vehicleId())).isZero();
                        assertThat(inTransaction(() -> repository.delete(unassigned.vehicleId()))).isFalse();
                } finally {
                        deleteUnassigned(unassigned.vehicleId());
                }

                Vehicle assigned = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                "PLATE-" + UUID.randomUUID(), supportedTemplate("SEATED_29"));
                inTransaction(status -> {
                        repository.insert(assigned, PERSISTED_VEHICLE_TYPE);
                        assignToTrip(assigned.vehicleId());
                        assertThatThrownBy(() -> repository.delete(assigned.vehicleId()))
                                        .isInstanceOf(InvalidDataAccessApiUsageException.class)
                                        .hasRootCauseInstanceOf(IllegalStateException.class)
                                        .hasMessageContaining("cannot be deleted");
                        assertThat(countVehicle(assigned.vehicleId())).isEqualTo(1);
                        assertThat(countSeats(assigned.vehicleId())).isEqualTo(assigned.capacity());
                        status.setRollbackOnly();
                });
        }

        @Test
        void readsLegacyLayoutWithoutMappingItToANewTemplate() {
                UUID vehicleId = UUID.randomUUID();
                List<SeatPosition> positions = List.of(
                                new SeatPosition("A1", 0, 0, 0),
                                new SeatPosition("A2", 0, 0, 2),
                                new SeatPosition("B1", 0, 1, 0),
                                new SeatPosition("B2", 0, 1, 2),
                                new SeatPosition("C1", 0, 2, 0),
                                new SeatPosition("C2", 0, 2, 2));
                VehicleLayoutTemplate legacyLayout = new VehicleLayoutTemplate("SEATED_6_1_DECK", positions);
                Vehicle legacyVehicle = Vehicle.create(vehicleId, "LEGACY-" + UUID.randomUUID(),
                                "LEGACY-PLATE-" + UUID.randomUUID(), legacyLayout);
                try {
                        inTransaction(() -> repository.insert(legacyVehicle, "Demo coach"));

                        Vehicle loaded = inTransaction(() -> repository.findById(vehicleId).orElseThrow());
                        assertThat(VehicleTemplateCatalog.findByCode(loaded.templateCode())).isEmpty();
                        assertThat(loaded.templateCode()).isEqualTo("SEATED_6_1_DECK");
                        assertThat(loaded.capacity()).isEqualTo(6);
                        assertThat(loaded.seatLayoutId()).isEqualTo(legacyVehicle.seatLayoutId());
                        assertThat(loaded.physicalSeats()).isEqualTo(legacyVehicle.physicalSeats());
                        assertThat(jdbc.queryForObject("SELECT vehicle_type FROM vehicle WHERE vehicle_id = ?",
                                        String.class, vehicleId)).isEqualTo("Demo coach");
                } finally {
                        deleteUnassigned(vehicleId);
                }
        }

        private Vehicle insertVehicle(VehicleLayoutTemplate template) {
                Vehicle vehicle = Vehicle.create(UUID.randomUUID(), "BUS-" + UUID.randomUUID(),
                                "PLATE-" + UUID.randomUUID(), template);
                inTransaction(() -> repository.insert(vehicle, PERSISTED_VEHICLE_TYPE));
                return vehicle;
        }

        private void assignToTrip(UUID vehicleId) {
                UUID routeId = UUID.randomUUID();
                UUID scheduleId = UUID.randomUUID();
                jdbc.update("INSERT INTO route (route_id, route_code, route_name) VALUES (?, ?, ?)",
                                routeId, "ROUTE-" + routeId, "Repository test route");
                UUID firstStop = UUID.randomUUID();
                UUID lastStop = UUID.randomUUID();
                jdbc.update("INSERT INTO stop (stop_id, stop_name, address) VALUES (?, 'First', 'Test')", firstStop);
                jdbc.update("INSERT INTO stop (stop_id, stop_name, address) VALUES (?, 'Last', 'Test')", lastStop);
                jdbc.update("INSERT INTO route_stop (route_id, stop_id, stop_order) VALUES (?, ?, 0)", routeId, firstStop);
                jdbc.update("INSERT INTO route_stop (route_id, stop_id, stop_order) VALUES (?, ?, 1)", routeId, lastStop);
                jdbc.update("""
                                INSERT INTO schedule (schedule_id, route_id, operating_days, first_stop_departure_time)
                                VALUES (?, ?, 'DAILY', ?)
                                """, scheduleId, routeId, LocalTime.of(8, 0));
                jdbc.update("""
                                INSERT INTO trip (trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                                VALUES (?, ?, ?, ?, ?, 'Scheduled')
                                """, UUID.randomUUID(), routeId, scheduleId, vehicleId, LocalDate.of(2026, 12, 1));
        }

        private void deleteUnassigned(UUID vehicleId) {
                if (countVehicle(vehicleId) > 0) {
                        inTransaction(() -> repository.delete(vehicleId));
                }
        }

        private int countVehicle(UUID vehicleId) {
                return jdbc.queryForObject("SELECT COUNT(*) FROM vehicle WHERE vehicle_id = ?", Integer.class,
                                vehicleId);
        }

        private int countSeats(UUID vehicleId) {
                return jdbc.queryForObject("SELECT COUNT(*) FROM physical_seat WHERE vehicle_id = ?", Integer.class,
                                vehicleId);
        }

        private VehicleLayoutTemplate supportedTemplate(String code) {
                return VehicleTemplateCatalog.findByCode(code).orElseThrow();
        }

        private VehicleLayoutTemplate withAlteredFirstPosition(VehicleLayoutTemplate template) {
                List<SeatPosition> positions = new ArrayList<>(template.seatPositions());
                SeatPosition first = positions.getFirst();
                positions.set(0, new SeatPosition("BROKEN", first.deck(), first.row() + 100, first.column() + 100));
                return new VehicleLayoutTemplate(template.templateCode(), positions);
        }

        private String vehicleType(UUID vehicleId) {
                return jdbc.queryForObject("SELECT vehicle_type FROM vehicle WHERE vehicle_id = ?",
                                String.class, vehicleId);
        }

        private <T> T inTransaction(java.util.function.Supplier<T> action) {
                return new TransactionTemplate(transactionManager).execute(status -> action.get());
        }

        private void inTransaction(Runnable action) {
                new TransactionTemplate(transactionManager).executeWithoutResult(status -> action.run());
        }

        private void inTransaction(java.util.function.Consumer<TransactionStatus> action) {
                new TransactionTemplate(transactionManager).executeWithoutResult(action::accept);
        }
}
