ALTER TABLE vehicle
    ADD COLUMN ever_assigned_to_trip BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE vehicle v
SET ever_assigned_to_trip = TRUE
WHERE EXISTS (
    SELECT 1
    FROM trip t
    WHERE t.vehicle_id = v.vehicle_id
);

CREATE FUNCTION guard_vehicle_assignment_history()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
BEGIN
    IF TG_OP = 'INSERT' THEN
        IF NEW.ever_assigned_to_trip THEN
            RAISE EXCEPTION 'Vehicle assignment history is managed by Trip assignment'
                USING ERRCODE = '23514';
        END IF;
        RETURN NEW;
    END IF;

    IF TG_OP = 'DELETE' THEN
        IF OLD.ever_assigned_to_trip THEN
            RAISE EXCEPTION 'An assigned Vehicle cannot be deleted'
                USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;

    IF NOT OLD.ever_assigned_to_trip
            AND NEW.ever_assigned_to_trip
            AND pg_trigger_depth() = 1 THEN
        RAISE EXCEPTION 'Vehicle assignment history is managed by Trip assignment'
            USING ERRCODE = '23514';
    END IF;

    IF OLD.ever_assigned_to_trip AND NOT NEW.ever_assigned_to_trip THEN
        RAISE EXCEPTION 'Vehicle assignment history cannot be cleared'
            USING ERRCODE = '23514';
    END IF;

    IF (OLD.ever_assigned_to_trip OR NEW.ever_assigned_to_trip)
            AND (NEW.vehicle_type IS DISTINCT FROM OLD.vehicle_type
                OR NEW.capacity IS DISTINCT FROM OLD.capacity
                OR NEW.layout_template IS DISTINCT FROM OLD.layout_template
                OR NEW.seat_layout_id IS DISTINCT FROM OLD.seat_layout_id) THEN
        RAISE EXCEPTION 'Assigned Vehicle structure cannot be changed'
            USING ERRCODE = '23514';
    END IF;

    RETURN NEW;
END;
$$;

CREATE TRIGGER vehicle_assignment_history_guard
BEFORE INSERT OR UPDATE OR DELETE ON vehicle
FOR EACH ROW
EXECUTE FUNCTION guard_vehicle_assignment_history();

CREATE FUNCTION record_trip_vehicle_assignment()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    affected_vehicle_ids UUID[];
    target_vehicle_id UUID;
    target_is_active BOOLEAN;
BEGIN
    IF TG_OP = 'UPDATE' THEN
        IF NEW.vehicle_id IS NOT DISTINCT FROM OLD.vehicle_id THEN
            RETURN NEW;
        END IF;
        affected_vehicle_ids := ARRAY[OLD.vehicle_id, NEW.vehicle_id];
    ELSE
        affected_vehicle_ids := ARRAY[NEW.vehicle_id];
    END IF;

    FOR target_vehicle_id IN
        SELECT DISTINCT ids.vehicle_id
        FROM unnest(affected_vehicle_ids) AS ids(vehicle_id)
        WHERE ids.vehicle_id IS NOT NULL
        ORDER BY ids.vehicle_id
    LOOP
        SELECT v.is_active
        INTO target_is_active
        FROM vehicle v
        WHERE v.vehicle_id = target_vehicle_id
        FOR UPDATE;

        IF NOT FOUND THEN
            RAISE EXCEPTION 'Vehicle % does not exist', target_vehicle_id
                USING ERRCODE = '23503';
        END IF;

        IF target_vehicle_id = NEW.vehicle_id AND target_is_active IS DISTINCT FROM TRUE THEN
            RAISE EXCEPTION 'Inactive Vehicle % cannot be assigned to a Trip', target_vehicle_id
                USING ERRCODE = '23514';
        END IF;

        UPDATE vehicle
        SET ever_assigned_to_trip = TRUE
        WHERE vehicle_id = target_vehicle_id;
    END LOOP;

    RETURN NEW;
END;
$$;

CREATE TRIGGER trip_vehicle_assignment_insert
BEFORE INSERT ON trip
FOR EACH ROW
EXECUTE FUNCTION record_trip_vehicle_assignment();

CREATE TRIGGER trip_vehicle_assignment_update
BEFORE UPDATE OF vehicle_id ON trip
FOR EACH ROW
EXECUTE FUNCTION record_trip_vehicle_assignment();

CREATE FUNCTION guard_assigned_physical_seat()
RETURNS TRIGGER
LANGUAGE plpgsql
AS $$
DECLARE
    affected_vehicle_ids UUID[];
    target_vehicle_id UUID;
    target_is_assigned BOOLEAN;
BEGIN
    IF TG_OP = 'UPDATE' THEN
        affected_vehicle_ids := ARRAY[OLD.vehicle_id, NEW.vehicle_id];
    ELSIF TG_OP = 'DELETE' THEN
        affected_vehicle_ids := ARRAY[OLD.vehicle_id];
    ELSE
        affected_vehicle_ids := ARRAY[NEW.vehicle_id];
    END IF;

    FOR target_vehicle_id IN
        SELECT DISTINCT ids.vehicle_id
        FROM unnest(affected_vehicle_ids) AS ids(vehicle_id)
        WHERE ids.vehicle_id IS NOT NULL
        ORDER BY ids.vehicle_id
    LOOP
        SELECT v.ever_assigned_to_trip
        INTO target_is_assigned
        FROM vehicle v
        WHERE v.vehicle_id = target_vehicle_id
        FOR UPDATE;

        IF FOUND AND target_is_assigned THEN
            RAISE EXCEPTION 'PhysicalSeat rows for an assigned Vehicle are immutable'
                USING ERRCODE = '23514';
        END IF;
    END LOOP;

    IF TG_OP = 'DELETE' THEN
        RETURN OLD;
    END IF;
    RETURN NEW;
END;
$$;

CREATE TRIGGER physical_seat_assignment_guard
BEFORE INSERT OR UPDATE OR DELETE ON physical_seat
FOR EACH ROW
EXECUTE FUNCTION guard_assigned_physical_seat();
