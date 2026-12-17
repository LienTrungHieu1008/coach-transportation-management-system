package vn.edu.team11.coach.trip.domain;

import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Validates the complete concrete journey required by BR-A03-02/03. */
public final class TripConfigurationPolicy {
    public enum Problem {
        STOP_ORDER, STOP_ID, STOP_TIME, LEG_FARE
    }

    public record Stop(UUID id, int index, Instant arrival, Instant departure) { }
    public record Fare(UUID fromStopId, UUID toStopId, long amountVnd) { }
    public record Result(Set<Problem> problems) {
        public Result { problems = Set.copyOf(problems); }
        public boolean valid() { return problems.isEmpty(); }
    }

    private record Leg(UUID from, UUID to) { }

    public Result validate(List<Stop> stops, List<Fare> fares) {
        Set<Problem> problems = new HashSet<>();
        if (stops == null || stops.size() < 2) {
            problems.add(Problem.STOP_ORDER);
            return new Result(problems);
        }
        if (fares == null) fares = List.of();
        Set<UUID> stopIds = new HashSet<>();
        Instant previous = null;
        for (int i = 0; i < stops.size(); i++) {
            Stop stop = stops.get(i);
            if (stop == null || stop.index() != i) {
                problems.add(Problem.STOP_ORDER);
                continue;
            }
            if (stop.id() == null || !stopIds.add(stop.id())) problems.add(Problem.STOP_ID);
            if ((i > 0 && stop.arrival() == null)
                    || (i < stops.size() - 1 && stop.departure() == null)) {
                problems.add(Problem.STOP_TIME);
            }
            if (stop.arrival() != null) {
                if (previous != null && !stop.arrival().isAfter(previous)) problems.add(Problem.STOP_TIME);
                previous = stop.arrival();
            }
            if (stop.departure() != null) {
                if (previous != null && stop.departure().isBefore(previous)) problems.add(Problem.STOP_TIME);
                previous = stop.departure();
            }
        }
        Set<Leg> expected = new HashSet<>();
        for (int i = 0; i < stops.size() - 1; i++) {
            Stop from = stops.get(i);
            Stop to = stops.get(i + 1);
            if (from != null && to != null && from.id() != null && to.id() != null) {
                expected.add(new Leg(from.id(), to.id()));
            }
        }
        Set<Leg> actual = new HashSet<>();
        Map<Leg, Long> amounts = new HashMap<>();
        for (Fare fare : fares) {
            if (fare == null || fare.fromStopId() == null || fare.toStopId() == null
                    || fare.amountVnd() < 0 || fare.amountVnd() > TripSearchPolicy.MAX_SAFE_INTEGER
                    || !actual.add(new Leg(fare.fromStopId(), fare.toStopId()))) {
                problems.add(Problem.LEG_FARE);
            } else {
                amounts.put(new Leg(fare.fromStopId(), fare.toStopId()), fare.amountVnd());
            }
        }
        if (expected.size() != stops.size() - 1 || !actual.equals(expected)) problems.add(Problem.LEG_FARE);
        long total = 0;
        for (int i = 0; i < stops.size() - 1; i++) {
            Stop from = stops.get(i);
            Stop to = stops.get(i + 1);
            Long amount = from == null || to == null ? null : amounts.get(new Leg(from.id(), to.id()));
            if (amount == null || total > TripSearchPolicy.MAX_SAFE_INTEGER - amount) {
                problems.add(Problem.LEG_FARE);
                break;
            }
            total += amount;
        }
        return new Result(problems);
    }
}
