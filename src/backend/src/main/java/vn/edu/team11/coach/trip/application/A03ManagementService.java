package vn.edu.team11.coach.trip.application;

import static vn.edu.team11.coach.trip.application.A03Models.*;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Collection;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import vn.edu.team11.coach.trip.contract.BookingTripGuardPort;
import vn.edu.team11.coach.trip.domain.TripConfigurationPolicy;
import vn.edu.team11.coach.trip.domain.TripConfigurationPolicy.Fare;
import vn.edu.team11.coach.trip.domain.TripConfigurationPolicy.Stop;

/** A03 writes use one READ_COMMITTED transaction and ordered row locks. */
@Service
public class A03ManagementService {
    private static final ZoneId LOCAL_ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Comparator<UUID> UUID_ORDER = Comparator.comparing(UUID::toString);
    private final JdbcTemplate jdbc;
    private final ObjectProvider<BookingTripGuardPort> bookingGuard;
    private final TripConfigurationPolicy configuration = new TripConfigurationPolicy();

    public A03ManagementService(JdbcTemplate jdbc, ObjectProvider<BookingTripGuardPort> bookingGuard) {
        this.jdbc = jdbc;
        this.bookingGuard = bookingGuard;
    }

    @Transactional(readOnly = true)
    public List<ScheduleView> schedules() {
        return jdbc.query("SELECT * FROM schedule ORDER BY schedule_id", (rs, row) -> schedule(rs));
    }

    @Transactional(readOnly = true)
    public ScheduleView schedule(UUID id) { return readSchedule(id); }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ScheduleView createSchedule(ScheduleInput input) {
        validateSchedule(input);
        lockEligibleRoute(input.routeId());
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO schedule(schedule_id, route_id, operating_days, first_stop_departure_time,
                                     operating_start_date, operating_end_date)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, input.routeId(), encodeDays(input.operatingDays()), input.firstDepartureTime(),
                input.startDate(), input.endDate());
        return readSchedule(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ScheduleView updateSchedule(UUID id, ScheduleInput input) {
        validateSchedule(input);
        UUID oldRouteId = readSchedule(id).routeId(); // discovery only
        lockRoutesAndStops(sortedIds(oldRouteId, input.routeId()));
        ScheduleView prior = lockSchedule(id);
        if (!prior.routeId().equals(oldRouteId)) throw stale();
        if (prior.retired()) throw conflict("SCHEDULE_RETIRED", "A retired Schedule cannot be revised.");
        eligibleRouteStops(input.routeId());
        jdbc.update("""
                UPDATE schedule SET route_id = ?, operating_days = ?, first_stop_departure_time = ?,
                                    operating_start_date = ?, operating_end_date = ? WHERE schedule_id = ?
                """, input.routeId(), encodeDays(input.operatingDays()), input.firstDepartureTime(),
                input.startDate(), input.endDate(), id);
        return readSchedule(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public ScheduleView retireSchedule(UUID id) {
        ScheduleView prior = lockSchedule(id);
        if (!prior.retired()) jdbc.update("UPDATE schedule SET retired = TRUE WHERE schedule_id = ?", id);
        return readSchedule(id);
    }

    @Transactional(readOnly = true)
    public GenerationPreview preview(GenerationInput input) {
        return prepare(input, false);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public List<TripView> confirm(GenerationInput input) {
        GenerationPreview preview = prepare(input, true);
        List<TripView> created = new ArrayList<>();
        for (LocalDate date : preview.departureDates()) {
            UUID tripId = UUID.randomUUID();
            ScheduleView schedule = readSchedule(input.scheduleId());
            jdbc.update("""
                    INSERT INTO trip(trip_id, route_id, schedule_id, vehicle_id, departure_date, status)
                    VALUES (?, ?, ?, ?, ?, 'Scheduled')
                    """, tripId, schedule.routeId(), input.scheduleId(), input.vehicleId(), date);
            for (TripStopView stop : makeStops(schedule, date, input.stops())) {
                jdbc.update("""
                        INSERT INTO trip_stop(trip_id, route_id, stop_id, planned_arrival_time, planned_departure_time)
                        VALUES (?, ?, ?, ?, ?)
                    """, tripId, schedule.routeId(), stop.stopId(), timestamp(stop.arrival()), timestamp(stop.departure()));
            }
            for (LegFare fare : input.fares()) {
                jdbc.update("INSERT INTO leg_fare(trip_id, from_stop_id, to_stop_id, fare_amount_vnd) VALUES (?, ?, ?, ?)",
                        tripId, fare.fromStopId(), fare.toStopId(), fare.amountVnd());
            }
            created.add(readTrip(tripId));
        }
        return List.copyOf(created);
    }

    @Transactional(readOnly = true)
    public List<TripView> trips() {
        return jdbc.queryForList("SELECT trip_id FROM trip ORDER BY departure_date, trip_id", UUID.class)
                .stream().map(this::readTrip).toList();
    }

    @Transactional(readOnly = true)
    public TripView trip(UUID id) { return readTrip(id); }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public TripView updateTrip(UUID id, TripUpdate input) {
        if (input == null || input.routeId() == null || input.vehicleId() == null
                || input.firstDepartureTime() == null) {
            throw invalid("trip", "Route, Vehicle and first departure time are required.");
        }
        TripView discovered = readTrip(id);
        lockRoutesAndStops(sortedIds(discovered.routeId(), input.routeId()));
        lockSchedule(discovered.scheduleId());
        for (UUID vehicleId : sortedIds(discovered.vehicleId(), input.vehicleId())) lockVehicleRow(vehicleId);
        lockTrip(id);
        TripView prior = readTrip(id);
        if (!prior.vehicleId().equals(discovered.vehicleId()) || !prior.routeId().equals(discovered.routeId())
                || !prior.scheduleId().equals(discovered.scheduleId())) {
            throw stale();
        }
        if (!"Scheduled".equals(prior.status())) throw conflict("TRIP_NOT_SCHEDULED", "Only Scheduled Trips can be edited.");
        boolean routeChanged = !prior.routeId().equals(input.routeId());
        boolean vehicleChanged = !prior.vehicleId().equals(input.vehicleId());
        if (vehicleChanged) {
            requireActiveVehicle(input.vehicleId());
        } else {
            requireVehicleLayoutComplete(input.vehicleId());
        }
        requireGuard(id, routeChanged || vehicleChanged, true);
        List<UUID> routeStops = eligibleRouteStops(input.routeId());
        List<TripStopView> stops = makeStops(prior.departureDate(), input.firstDepartureTime(), input.stops());
        validateConfiguration(routeStops, stops, input.fares());
        checkOverlap(input.vehicleId(), stops, id);
        jdbc.update("DELETE FROM leg_fare WHERE trip_id = ?", id);
        if (!prior.routeId().equals(input.routeId())) jdbc.update("DELETE FROM trip_stop WHERE trip_id = ?", id);
        jdbc.update("UPDATE trip SET vehicle_id = ?, route_id = ? WHERE trip_id = ?", input.vehicleId(), input.routeId(), id);
        for (TripStopView stop : stops) {
            jdbc.update("""
                    INSERT INTO trip_stop(trip_id, route_id, stop_id, planned_arrival_time, planned_departure_time)
                    VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (trip_id, stop_id) DO UPDATE SET
                        planned_arrival_time = EXCLUDED.planned_arrival_time,
                        planned_departure_time = EXCLUDED.planned_departure_time
                    """, id, input.routeId(), stop.stopId(), timestamp(stop.arrival()), timestamp(stop.departure()));
        }
        for (LegFare fare : input.fares()) {
            jdbc.update("INSERT INTO leg_fare(trip_id, from_stop_id, to_stop_id, fare_amount_vnd) VALUES (?, ?, ?, ?)",
                    id, fare.fromStopId(), fare.toStopId(), fare.amountVnd());
        }
        return readTrip(id);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public void deleteTrip(UUID id) {
        TripView discovered = readTrip(id);
        lockSchedule(discovered.scheduleId());
        lockVehicleRow(discovered.vehicleId());
        lockTrip(id);
        TripView prior = readTrip(id);
        if (!prior.vehicleId().equals(discovered.vehicleId())
                || !prior.scheduleId().equals(discovered.scheduleId())) throw stale();
        if (!"Scheduled".equals(prior.status())) throw conflict("TRIP_NOT_SCHEDULED", "Only unused Scheduled Trips can be deleted.");
        requireGuard(id, false, false);
        jdbc.update("DELETE FROM leg_fare WHERE trip_id = ?", id);
        jdbc.update("DELETE FROM trip_stop WHERE trip_id = ?", id);
        jdbc.update("DELETE FROM trip WHERE trip_id = ?", id);
    }

    private GenerationPreview prepare(GenerationInput input, boolean locking) {
        if (input == null || input.scheduleId() == null || input.vehicleId() == null
                || input.startDate() == null || input.endDate() == null) {
            throw invalid("generation", "Schedule, Vehicle and date range are required.");
        }
        long days = java.time.temporal.ChronoUnit.DAYS.between(input.startDate(), input.endDate()) + 1;
        if (days < 1 || days > 30) throw invalid("endDate", "Select one to 30 inclusive calendar days.");
        ScheduleView discovered = readSchedule(input.scheduleId());
        if (locking) lockEligibleRoute(discovered.routeId());
        ScheduleView schedule = locking ? lockSchedule(input.scheduleId()) : discovered;
        if (!schedule.routeId().equals(discovered.routeId())) throw stale();
        if (schedule.retired() || schedule.startDate() == null || schedule.endDate() == null) {
            throw conflict("SCHEDULE_NOT_GENERATABLE", "Schedule is retired or lacks an operating range.");
        }
        if (input.startDate().isBefore(schedule.startDate()) || input.endDate().isAfter(schedule.endDate())) {
            throw invalid("startDate", "Generation dates must be within the Schedule operating range.");
        }
        List<UUID> routeStops = locking ? routeStops(schedule.routeId()) : eligibleRouteStops(schedule.routeId());
        if (locking) lockVehicle(input.vehicleId());
        requireActiveVehicle(input.vehicleId());
        List<LocalDate> dates = input.startDate().datesUntil(input.endDate().plusDays(1))
                .filter(date -> schedule.operatingDays().contains(date.getDayOfWeek())).toList();
        if (dates.isEmpty()) throw invalid("operatingDays", "No operating date falls within the selected range.");
        List<TripStopView> firstStops = makeStops(schedule, dates.getFirst(), input.stops());
        validateConfiguration(routeStops, firstStops, input.fares());
        if (locking) lockVehicleTrips(input.vehicleId());
        Instant previousCandidateEnd = null;
        for (LocalDate date : dates) {
            List<TripStopView> candidate = makeStops(schedule, date, input.stops());
            if (previousCandidateEnd != null && candidate.getFirst().departure().isBefore(previousCandidateEnd)) {
                throw conflict("VEHICLE_TIME_CONFLICT", "Generated Trips overlap each other.");
            }
            previousCandidateEnd = candidate.getLast().arrival();
            if (jdbc.queryForObject("SELECT EXISTS(SELECT 1 FROM trip WHERE schedule_id = ? AND departure_date = ?)",
                    Boolean.class, input.scheduleId(), date)) {
                throw conflict("DUPLICATE_GENERATION", "A Trip already exists for this Schedule and date.");
            }
            checkOverlap(input.vehicleId(), candidate, null);
        }
        return new GenerationPreview(dates, input.scheduleId(), input.vehicleId(), firstStops, List.copyOf(input.fares()));
    }

    private void validateSchedule(ScheduleInput input) {
        if (input == null || input.routeId() == null || input.startDate() == null || input.endDate() == null
                || input.firstDepartureTime() == null || input.operatingDays() == null
                || input.operatingDays().isEmpty() || input.operatingDays().stream().anyMatch(Objects::isNull)) {
            throw invalid("schedule", "Route, dates, weekdays and first departure time are required.");
        }
        if (input.startDate().isAfter(input.endDate())) throw invalid("endDate", "End date precedes start date.");
    }

    private static String encodeDays(Set<DayOfWeek> days) {
        return days.stream().sorted().map(DayOfWeek::name).reduce((a, b) -> a + "," + b).orElseThrow();
    }

    private static Set<DayOfWeek> decodeDays(String value) {
        if ("DAILY".equals(value)) return EnumSet.allOf(DayOfWeek.class);
        try {
            return Arrays.stream(value.split(",")).map(DayOfWeek::valueOf)
                    .collect(java.util.stream.Collectors.toCollection(() -> EnumSet.noneOf(DayOfWeek.class)));
        } catch (IllegalArgumentException ex) {
            return Set.of(); // Legacy free-text values remain readable but cannot generate.
        }
    }

    private static ScheduleView schedule(ResultSet rs) throws SQLException {
        return new ScheduleView(rs.getObject("schedule_id", UUID.class), rs.getObject("route_id", UUID.class),
                rs.getObject("operating_start_date", LocalDate.class), rs.getObject("operating_end_date", LocalDate.class),
                decodeDays(rs.getString("operating_days")), rs.getObject("first_stop_departure_time", LocalTime.class),
                rs.getBoolean("retired"));
    }

    private ScheduleView readSchedule(UUID id) {
        return jdbc.query("SELECT * FROM schedule WHERE schedule_id = ?", (rs, row) -> schedule(rs), id)
                .stream().findFirst().orElseThrow(() -> missing("SCHEDULE_NOT_FOUND"));
    }

    private ScheduleView lockSchedule(UUID id) {
        jdbc.query("SELECT schedule_id FROM schedule WHERE schedule_id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), id).stream().findFirst()
                .orElseThrow(() -> missing("SCHEDULE_NOT_FOUND"));
        return readSchedule(id);
    }

    private List<UUID> eligibleRouteStops(UUID routeId) {
        Boolean active = jdbc.query("SELECT is_active FROM route WHERE route_id = ?",
                (rs, row) -> rs.getBoolean(1), routeId).stream().findFirst()
                .orElseThrow(() -> missing("ROUTE_NOT_FOUND"));
        if (!active) throw conflict("ROUTE_INACTIVE", "Route is inactive.");
        var rows = jdbc.query("""
                SELECT rs.stop_id, rs.stop_order, s.is_active FROM route_stop rs
                JOIN stop s ON s.stop_id = rs.stop_id WHERE rs.route_id = ? ORDER BY rs.stop_order
                """, (rs, row) -> new RouteStopRow(rs.getObject(1, UUID.class), rs.getInt(2), rs.getBoolean(3)), routeId);
        if (rows.size() < 2) throw conflict("ROUTE_INCOMPLETE", "Route needs at least two Stops.");
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).order() != i || !rows.get(i).active()) {
                throw conflict("ROUTE_INCOMPLETE", "Route Stops must be active and consecutively ordered.");
            }
        }
        return rows.stream().map(RouteStopRow::id).toList();
    }

    private record RouteStopRow(UUID id, int order, boolean active) { }

    private void lockEligibleRoute(UUID routeId) {
        lockRoutesAndStops(List.of(routeId));
        eligibleRouteStops(routeId);
    }

    private void lockRoutesAndStops(List<UUID> routeIds) {
        for (UUID routeId : routeIds) {
            jdbc.query("SELECT route_id FROM route WHERE route_id = ? FOR UPDATE",
                    (rs, row) -> rs.getObject(1, UUID.class), routeId)
                    .stream().findFirst().orElseThrow(() -> missing("ROUTE_NOT_FOUND"));
        }
        List<UUID> stopIds = new ArrayList<>();
        for (UUID routeId : routeIds) {
            stopIds.addAll(jdbc.queryForList("SELECT stop_id FROM route_stop WHERE route_id = ?", UUID.class, routeId));
        }
        stopIds = canonicalIds(stopIds);
        for (UUID stopId : stopIds) jdbc.query("SELECT stop_id FROM stop WHERE stop_id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), stopId);
    }

    private List<UUID> routeStops(UUID routeId) { return eligibleRouteStops(routeId); }

    private void lockVehicle(UUID id) {
        lockVehicleRow(id);
        requireActiveVehicle(id);
    }

    private void lockVehicleRow(UUID id) {
        jdbc.query("SELECT vehicle_id FROM vehicle WHERE vehicle_id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), id).stream().findFirst()
                .orElseThrow(() -> missing("VEHICLE_NOT_FOUND"));
    }

    private void requireActiveVehicle(UUID id) {
        Boolean active = jdbc.query("""
                SELECT v.is_active AND v.capacity > 0 AND
                    (SELECT count(*) FROM physical_seat ps WHERE ps.vehicle_id = v.vehicle_id) = v.capacity
                FROM vehicle v WHERE v.vehicle_id = ?
                """, (rs, row) -> rs.getBoolean(1), id).stream().findFirst()
                .orElseThrow(() -> missing("VEHICLE_NOT_FOUND"));
        if (!active) throw conflict("VEHICLE_INACTIVE_OR_INCOMPLETE", "Vehicle is inactive or has an incomplete seat layout.");
    }

    private void requireVehicleLayoutComplete(UUID id) {
        Boolean complete = jdbc.query("""
                SELECT v.capacity > 0 AND
                    (SELECT count(*) FROM physical_seat ps WHERE ps.vehicle_id = v.vehicle_id) = v.capacity
                FROM vehicle v WHERE v.vehicle_id = ?
                """, (rs, row) -> rs.getBoolean(1), id).stream().findFirst()
                .orElseThrow(() -> missing("VEHICLE_NOT_FOUND"));
        if (!complete) throw conflict("VEHICLE_INACTIVE_OR_INCOMPLETE", "Vehicle has an incomplete seat layout.");
    }

    private void lockVehicleTrips(UUID vehicleId) {
        var ids = canonicalIds(jdbc.queryForList("SELECT trip_id FROM trip WHERE vehicle_id = ?",
                UUID.class, vehicleId));
        for (UUID id : ids) lockTrip(id);
    }

    private void lockTrip(UUID id) {
        jdbc.query("SELECT trip_id FROM trip WHERE trip_id = ? FOR UPDATE",
                (rs, row) -> rs.getObject(1, UUID.class), id).stream().findFirst()
                .orElseThrow(() -> missing("TRIP_NOT_FOUND"));
    }

    private List<TripStopView> makeStops(ScheduleView schedule, LocalDate date, List<StopTiming> timings) {
        return makeStops(date, schedule.firstDepartureTime(), timings);
    }

    private List<TripStopView> makeStops(LocalDate date, LocalTime firstDepartureTime, List<StopTiming> timings) {
        if (timings == null || timings.size() < 2) throw invalid("stops", "Provide all Route Stops.");
        ZonedDateTime base = date.atTime(firstDepartureTime).atZone(LOCAL_ZONE);
        List<TripStopView> result = new ArrayList<>();
        for (int i = 0; i < timings.size(); i++) {
            StopTiming timing = timings.get(i);
            if (timing == null || timing.stopId() == null) throw invalid("stops", "Stop ID is required.");
            Instant arrival = instant(base, timing.arrivalOffsetMinutes());
            Instant departure = instant(base, timing.departureOffsetMinutes());
            result.add(new TripStopView(timing.stopId(), i, arrival, departure));
        }
        if (!Objects.equals(timings.getFirst().departureOffsetMinutes(), 0L)) {
            throw invalid("stops", "First Stop departure offset must be zero.");
        }
        return List.copyOf(result);
    }

    private static Instant instant(ZonedDateTime base, Long offsetMinutes) {
        if (offsetMinutes == null) return null;
        if (offsetMinutes < 0) throw invalid("stops", "Stop offsets must be nonnegative.");
        try { return base.plusMinutes(offsetMinutes).toInstant(); }
        catch (java.time.DateTimeException ex) { throw invalid("stops", "Stop offset is outside supported dates."); }
    }

    private void validateConfiguration(List<UUID> routeStops, List<TripStopView> stops, List<LegFare> fares) {
        if (routeStops.size() != stops.size()) throw invalid("stops", "Provide exactly the Route Stops.");
        for (int i = 0; i < routeStops.size(); i++) {
            if (!routeStops.get(i).equals(stops.get(i).stopId())) throw invalid("stops", "Stops must follow Route order.");
        }
        if (fares == null) throw invalid("fares", "Provide every consecutive Leg Fare.");
        List<Fare> configFares = new ArrayList<>();
        for (LegFare fare : fares) {
            if (fare == null || fare.amountVnd() == null) throw invalid("fares", "Every Leg Fare is required.");
            configFares.add(new Fare(fare.fromStopId(), fare.toStopId(), fare.amountVnd()));
        }
        var result = configuration.validate(stops.stream()
                .map(stop -> new Stop(stop.stopId(), stop.stopOrder(), stop.arrival(), stop.departure())).toList(), configFares);
        if (!result.valid()) throw invalid("stops", "Stop times or consecutive Leg Fares are invalid: " + result.problems());
    }

    private void checkOverlap(UUID vehicleId, List<TripStopView> stops, UUID excludeTripId) {
        Instant start = stops.getFirst().departure();
        Instant end = stops.getLast().arrival();
        if (start == null || end == null || !end.isAfter(start)) throw invalid("stops", "Trip interval is invalid.");
        var trips = jdbc.query("""
                SELECT trip_id, route_id FROM trip
                WHERE vehicle_id = ? AND status <> 'Cancelled'
                  AND (?::uuid IS NULL OR trip_id <> ?::uuid)
                """, (rs, row) -> new ExistingTrip(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class)),
                vehicleId, excludeTripId, excludeTripId);
        for (ExistingTrip trip : trips) {
            OperationalInterval interval = operationalInterval(trip);
            if (interval.start().isBefore(end) && interval.end().isAfter(start)) {
                throw conflict("VEHICLE_TIME_CONFLICT", "Vehicle is assigned to an overlapping Trip.");
            }
        }
    }

    private record ExistingTrip(UUID id, UUID routeId) { }
    private record OperationalInterval(Instant start, Instant end) { }
    private record OperationalStop(int order, Instant arrival, Instant departure, boolean present) { }

    private OperationalInterval operationalInterval(ExistingTrip trip) {
        var rows = jdbc.query("""
                SELECT rs.stop_order, ts.planned_arrival_time, ts.planned_departure_time,
                       ts.trip_id IS NOT NULL
                FROM route_stop rs LEFT JOIN trip_stop ts
                  ON ts.route_id = rs.route_id AND ts.stop_id = rs.stop_id AND ts.trip_id = ?
                WHERE rs.route_id = ? ORDER BY rs.stop_order
                """, (rs, row) -> new OperationalStop(rs.getInt(1), instantOrNull(rs, 2),
                instantOrNull(rs, 3), rs.getBoolean(4)), trip.id(), trip.routeId());
        Integer stored = jdbc.queryForObject("SELECT count(*) FROM trip_stop WHERE trip_id = ?", Integer.class, trip.id());
        if (rows.size() < 2 || !Objects.equals(stored, rows.size())) throw unverifiableInterval();
        Instant previous = null;
        for (int i = 0; i < rows.size(); i++) {
            OperationalStop stop = rows.get(i);
            if (!stop.present() || stop.order() != i || (i > 0 && stop.arrival() == null)
                    || (i < rows.size() - 1 && stop.departure() == null)) throw unverifiableInterval();
            if (stop.arrival() != null) {
                if (previous != null && !stop.arrival().isAfter(previous)) throw unverifiableInterval();
                previous = stop.arrival();
            }
            if (stop.departure() != null) {
                if (previous != null && stop.departure().isBefore(previous)) throw unverifiableInterval();
                previous = stop.departure();
            }
        }
        Instant firstDeparture = rows.getFirst().departure();
        Instant terminalArrival = rows.getLast().arrival();
        if (firstDeparture == null || terminalArrival == null || !terminalArrival.isAfter(firstDeparture)) {
            throw unverifiableInterval();
        }
        return new OperationalInterval(firstDeparture, terminalArrival);
    }

    private static Instant instantOrNull(ResultSet rs, int column) throws SQLException {
        var value = rs.getObject(column, java.time.OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static A03Failure unverifiableInterval() {
        return conflict("VEHICLE_INTERVAL_UNVERIFIABLE", "An assigned Trip has incomplete or invalid operational times.");
    }

    private TripView readTrip(UUID id) {
        var head = jdbc.query("""
                SELECT trip_id, trip_code, schedule_id, route_id, vehicle_id, departure_date, status
                FROM trip WHERE trip_id = ?
                """, (rs, row) -> new TripHead(rs.getObject(1, UUID.class), rs.getString(2),
                rs.getObject(3, UUID.class), rs.getObject(4, UUID.class), rs.getObject(5, UUID.class),
                rs.getObject(6, LocalDate.class), rs.getString(7)), id).stream().findFirst()
                .orElseThrow(() -> missing("TRIP_NOT_FOUND"));
        List<TripStopView> stops = jdbc.query("""
                SELECT ts.stop_id, rs.stop_order, ts.planned_arrival_time, ts.planned_departure_time
                FROM trip_stop ts JOIN route_stop rs ON rs.route_id = ts.route_id AND rs.stop_id = ts.stop_id
                WHERE ts.trip_id = ? ORDER BY rs.stop_order
                """, (rs, row) -> new TripStopView(rs.getObject(1, UUID.class), rs.getInt(2),
                rs.getObject(3, java.time.OffsetDateTime.class) == null ? null : rs.getObject(3, java.time.OffsetDateTime.class).toInstant(),
                rs.getObject(4, java.time.OffsetDateTime.class) == null ? null : rs.getObject(4, java.time.OffsetDateTime.class).toInstant()), id);
        List<LegFare> fares = jdbc.query("""
                SELECT lf.from_stop_id, lf.to_stop_id, lf.fare_amount_vnd FROM leg_fare lf
                JOIN route_stop rs ON rs.route_id = ? AND rs.stop_id = lf.from_stop_id
                WHERE lf.trip_id = ? ORDER BY rs.stop_order
                """,
                (rs, row) -> new LegFare(rs.getObject(1, UUID.class), rs.getObject(2, UUID.class), rs.getLong(3)),
                head.routeId(), id);
        return new TripView(id, head.code(), head.scheduleId(), head.routeId(), head.vehicleId(), head.date(),
                head.status(), stops, fares);
    }

    private record TripHead(UUID id, String code, UUID scheduleId, UUID routeId, UUID vehicleId,
                            LocalDate date, String status) { }

    private void requireGuard(UUID id, boolean routeOrVehicleChanged, boolean edit) {
        BookingTripGuardPort guard = bookingGuard.getIfAvailable();
        if (guard == null) throw new A03Failure(503, "BOOKING_GUARD_UNAVAILABLE", null, "Booking protection cannot be verified.");
        BookingTripGuardPort.ProtectedAllocationFacts facts;
        try {
            facts = guard.getProtectedAllocations(id, Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS));
        } catch (RuntimeException unavailable) {
            throw new A03Failure(503, "BOOKING_GUARD_UNAVAILABLE", null, "Booking protection cannot be verified.");
        }
        if (facts == null || !consistentGuardFacts(facts)) {
            throw new A03Failure(503, "BOOKING_GUARD_UNAVAILABLE", null, "Booking protection cannot be verified.");
        }
        if (!edit && facts.hasBookingHistory()) throw conflict("TRIP_HAS_BOOKING_HISTORY", "Referenced Trip cannot be deleted.");
        if (edit && routeOrVehicleChanged && facts.hasBookingHistory()) {
            throw conflict("TRIP_HAS_BOOKING_HISTORY", "Route or Vehicle cannot change after Booking history.");
        }
        if (facts.protectedByAllocation()) throw conflict("TRIP_PROTECTED", "Effective allocations protect this Trip.");
    }

    private static boolean consistentGuardFacts(BookingTripGuardPort.ProtectedAllocationFacts facts) {
        if (facts.confirmedCount() < 0 || facts.effectiveHoldCount() < 0) return false;
        long totalProtected = facts.confirmedCount() + facts.effectiveHoldCount();
        if (facts.protectedByAllocation()) {
            return facts.hasBookingHistory() && totalProtected > 0;
        }
        return totalProtected == 0;
    }

    static List<UUID> sortedIds(UUID first, UUID second) {
        return canonicalIds(Arrays.asList(first, second));
    }

    static List<UUID> canonicalIds(Collection<UUID> ids) {
        return ids.stream().distinct().sorted(UUID_ORDER).toList();
    }

    private static Timestamp timestamp(Instant value) { return value == null ? null : Timestamp.from(value); }

    private static A03Failure invalid(String field, String message) {
        return new A03Failure(422, "INVALID_A03_INPUT", field, message);
    }
    private static A03Failure missing(String code) { return new A03Failure(404, code, null, "Record not found."); }
    private static A03Failure conflict(String code, String message) { return new A03Failure(409, code, null, message); }
    private static A03Failure stale() { return new A03Failure(409, "STALE_DISCOVERY", null, "Retry with current data."); }
}
