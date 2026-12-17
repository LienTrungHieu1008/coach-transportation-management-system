package vn.edu.team11.coach.trip.application;

import java.util.List;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.Filters;
import vn.edu.team11.coach.trip.application.UpcomingDeparturesModels.TripRow;

public interface UpcomingDeparturesRepository {
    List<TripRow> load(Filters filters);
}
