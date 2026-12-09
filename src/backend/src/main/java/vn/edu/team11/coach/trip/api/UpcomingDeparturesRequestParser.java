package vn.edu.team11.coach.trip.api;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.Set;
import java.util.UUID;

import org.springframework.stereotype.Component;
import org.springframework.util.MultiValueMap;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesException;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Filters;
import vn.edu.team11.coach.trip.contract.TripStatus;

@Component
public class UpcomingDeparturesRequestParser {
    private static final ZoneId ZONE = ZoneId.of("Asia/Ho_Chi_Minh");
    private static final Set<String> ALLOWED = Set.of("fromDate", "toDate", "routeId", "status");

    public Filters parse(MultiValueMap<String, String> parameters, Clock clock) {
        for (String key : parameters.keySet()) if (!ALLOWED.contains(key)) throw UpcomingDeparturesException.invalid(key);
        String from = value(parameters, "fromDate");
        String to = value(parameters, "toDate");
        if ((from == null) != (to == null)) throw UpcomingDeparturesException.invalid(from == null ? "fromDate" : "toDate");
        LocalDate today = clock.instant().atZone(ZONE).toLocalDate();
        LocalDate fromDate = from == null ? today : date(from, "fromDate");
        LocalDate toDate = to == null ? today : date(to, "toDate");
        if (fromDate.isAfter(toDate) || toDate.isAfter(fromDate.plusDays(6))) throw UpcomingDeparturesException.range();
        String route = value(parameters, "routeId");
        String status = value(parameters, "status");
        return new Filters(fromDate, toDate, route == null ? null : uuid(route), status == null ? null : status(status));
    }

    private String value(MultiValueMap<String, String> parameters, String key) {
        if (!parameters.containsKey(key)) return null;
        var values = parameters.get(key);
        if (values == null || values.size() != 1 || values.getFirst() == null || values.getFirst().isBlank())
            throw UpcomingDeparturesException.invalid(key);
        return values.getFirst();
    }

    private LocalDate date(String value, String key) {
        if (!value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw UpcomingDeparturesException.invalid(key);
        try { return LocalDate.parse(value); }
        catch (DateTimeParseException exception) { throw UpcomingDeparturesException.invalid(key); }
    }

    private UUID uuid(String value) {
        if (!value.matches("[0-9a-fA-F]{8}(-[0-9a-fA-F]{4}){3}-[0-9a-fA-F]{12}"))
            throw UpcomingDeparturesException.invalid("routeId");
        return UUID.fromString(value);
    }

    private TripStatus status(String value) {
        try { return TripStatus.valueOf(value); }
        catch (IllegalArgumentException exception) { throw UpcomingDeparturesException.invalid("status"); }
    }
}
