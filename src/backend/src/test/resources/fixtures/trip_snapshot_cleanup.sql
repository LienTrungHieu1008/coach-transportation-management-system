-- Used only by classes that configure their own dedicated Flyway/Hikari schema.
-- Every V3/V4 table in this owned schema that can reference the fixture is listed;
-- no CASCADE can reach another table or schema. V7 history guards remain enabled.
TRUNCATE TABLE seat_allocation, booking_seat, booking,
    leg_fare, trip_stop, trip, schedule, physical_seat, vehicle,
    route_stop, stop, route;
