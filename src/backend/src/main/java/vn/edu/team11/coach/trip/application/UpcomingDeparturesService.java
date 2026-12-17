package vn.edu.team11.coach.trip.application;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import vn.edu.team11.coach.booking.contract.BookingQueryPort;
import vn.edu.team11.coach.booking.contract.BookingTicketRetrievalException;
import vn.edu.team11.coach.booking.contract.TripTicketCounts;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Filters;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Item;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Response;

@Service
public class UpcomingDeparturesService {
    private final UpcomingDeparturesRepository repository;
    private final ObjectProvider<BookingQueryPort> ticketProvider;
    private final Clock clock;

    public UpcomingDeparturesService(UpcomingDeparturesRepository repository,
                                     ObjectProvider<BookingQueryPort> ticketProvider,
                                     @Qualifier("upcomingDeparturesClock") Clock clock) {
        this.repository = repository;
        this.ticketProvider = ticketProvider;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Response list(Filters filters) {
        return list(filters, clock.instant());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Response list(Filters filters, Instant asOf) {
        var trips = repository.load(filters);
        BookingQueryPort provider = ticketProvider.getIfAvailable();
        Map<UUID, TripTicketCounts> counts = Map.of();
        if (provider != null && !trips.isEmpty()) {
            try {
                counts = provider.getTicketCountsByTripIds(trips.stream().map(row -> row.tripId()).toList());
            } catch (BookingTicketRetrievalException | DataAccessException exception) {
                throw UpcomingDeparturesException.unavailable(exception);
            }
            if (counts == null || counts.size() != trips.size())
                throw UpcomingDeparturesException.unavailable(new IllegalStateException("Incomplete Ticket aggregate"));
        }
        Map<UUID, TripTicketCounts> verified = counts;
        List<Item> items = trips.stream().map(row -> {
            TripTicketCounts count = provider == null ? null : verified.get(row.tripId());
            if (provider != null && (count == null || count.confirmedIssuedTicketCount() < 0
                    || count.checkedInTicketCount() < 0
                    || count.checkedInTicketCount() > count.confirmedIssuedTicketCount()))
                throw UpcomingDeparturesException.unavailable(new IllegalStateException("Invalid Ticket aggregate"));
            return new Item(row.tripId(), row.tripCode(), row.route(), row.firstStopDepartureTime(), row.vehicle(),
                    row.status(), count == null ? null : count.confirmedIssuedTicketCount(),
                    count == null ? null : count.checkedInTicketCount(), count != null);
        }).toList();
        return new Response(items, filters, asOf);
    }
}
