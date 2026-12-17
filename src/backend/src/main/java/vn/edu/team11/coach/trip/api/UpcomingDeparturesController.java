package vn.edu.team11.coach.trip.api;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import vn.edu.team11.coach.trip.application.UpcomingDeparturesException;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Response;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesService;

@RestController
public class UpcomingDeparturesController {
    private static final Logger LOG = LoggerFactory.getLogger(UpcomingDeparturesController.class);
    private final UpcomingDeparturesService service;
    private final UpcomingDeparturesRequestParser parser;
    private final Clock clock;

    public UpcomingDeparturesController(UpcomingDeparturesService service, UpcomingDeparturesRequestParser parser,
                                        @Qualifier("upcomingDeparturesClock") Clock clock) {
        this.service = service;
        this.parser = parser;
        this.clock = clock;
    }

    @GetMapping("/api/v1/staff/upcoming-departures")
    public ResponseEntity<Response> list(@RequestParam MultiValueMap<String, String> params) {
        var asOf = clock.instant();
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(service.list(parser.parse(params, Clock.fixed(asOf, ZoneOffset.UTC)), asOf));
    }

    @ExceptionHandler(UpcomingDeparturesException.class)
    ResponseEntity<Map<String, Object>> known(UpcomingDeparturesException error) {
        if (error.status() == 503) LOG.error("Upcoming departures unavailable", error);
        return error(error.status(), error.code(), error.getMessage(), error.fieldErrors());
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> unexpected(Exception exception) {
        LOG.error("Unexpected upcoming departures failure", exception);
        return error(500, "INTERNAL_ERROR", "The request could not be completed.", List.of());
    }

    private ResponseEntity<Map<String, Object>> error(int status, String code, String message, List<?> fields) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(
                Map.of("code", code, "message", message, "fieldErrors", fields));
    }
}
