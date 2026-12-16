-- Provisional A02 allocation. Coordinate V5/V6/V7 ordering before merge.
ALTER TABLE route ADD COLUMN ever_assigned BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE stop ADD COLUMN ever_used BOOLEAN NOT NULL DEFAULT FALSE;

UPDATE route r SET ever_assigned = TRUE WHERE EXISTS
    (SELECT 1 FROM trip t WHERE t.route_id = r.route_id);
UPDATE stop s SET ever_used = TRUE WHERE EXISTS
    (SELECT 1 FROM route_stop rs WHERE rs.stop_id = s.stop_id);

CREATE FUNCTION a02_route_stop_guard() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE locked_route route%ROWTYPE;
DECLARE selected_stop stop%ROWTYPE;
BEGIN
    IF TG_OP = 'UPDATE' AND NEW.route_id <> OLD.route_id THEN
        RAISE EXCEPTION 'A02_ROUTE_STOP_ROUTE_IMMUTABLE' USING ERRCODE = '23514';
    END IF;
    IF TG_OP <> 'INSERT' THEN
        SELECT * INTO locked_route FROM route WHERE route_id = OLD.route_id FOR UPDATE;
        IF locked_route.ever_assigned THEN
            RAISE EXCEPTION 'A02_ROUTE_USED' USING ERRCODE = '23514';
        END IF;
    END IF;
    IF TG_OP <> 'DELETE' THEN
        IF TG_OP = 'INSERT' OR NEW.route_id <> OLD.route_id THEN
            SELECT * INTO locked_route FROM route WHERE route_id = NEW.route_id FOR UPDATE;
        END IF;
        IF locked_route.ever_assigned THEN
            RAISE EXCEPTION 'A02_ROUTE_USED' USING ERRCODE = '23514';
        END IF;
        SELECT * INTO selected_stop FROM stop WHERE stop_id = NEW.stop_id FOR UPDATE;
        IF NOT selected_stop.is_active THEN
            RAISE EXCEPTION 'A02_STOP_INACTIVE' USING ERRCODE = '23514';
        END IF;
        UPDATE stop SET ever_used = TRUE WHERE stop_id = NEW.stop_id AND NOT ever_used;
    END IF;
    RETURN COALESCE(NEW, OLD);
END $$;
CREATE TRIGGER a02_route_stop_guard_trigger BEFORE INSERT OR UPDATE OR DELETE ON route_stop
    FOR EACH ROW EXECUTE FUNCTION a02_route_stop_guard();

CREATE FUNCTION a02_trip_assignment_guard() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE selected_route route%ROWTYPE;
BEGIN
    IF TG_OP = 'INSERT' OR NEW.route_id <> OLD.route_id THEN
        SELECT * INTO selected_route FROM route WHERE route_id = NEW.route_id FOR UPDATE;
        PERFORM s.stop_id FROM route_stop rs JOIN stop s ON s.stop_id = rs.stop_id
            WHERE rs.route_id = NEW.route_id ORDER BY s.stop_id FOR UPDATE OF s;
        IF NOT selected_route.is_active OR EXISTS (
            SELECT 1 FROM route_stop rs JOIN stop s ON s.stop_id = rs.stop_id
            WHERE rs.route_id = NEW.route_id AND NOT s.is_active
        ) OR (SELECT count(*) < 2 OR min(stop_order) <> 0 OR max(stop_order) <> count(*) - 1
              FROM route_stop WHERE route_id = NEW.route_id
        ) THEN
            RAISE EXCEPTION 'A02_ASSIGNMENT_INACTIVE' USING ERRCODE = '23514';
        END IF;
        UPDATE route SET ever_assigned = TRUE WHERE route_id = NEW.route_id AND NOT ever_assigned;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER a02_trip_assignment_guard_trigger BEFORE INSERT OR UPDATE OF route_id ON trip
    FOR EACH ROW EXECUTE FUNCTION a02_trip_assignment_guard();

CREATE FUNCTION a02_schedule_assignment_guard() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE selected_route route%ROWTYPE;
BEGIN
    IF TG_OP = 'INSERT' OR NEW.route_id <> OLD.route_id THEN
        SELECT * INTO selected_route FROM route WHERE route_id = NEW.route_id FOR UPDATE;
        PERFORM s.stop_id FROM route_stop rs JOIN stop s ON s.stop_id = rs.stop_id
            WHERE rs.route_id = NEW.route_id ORDER BY s.stop_id FOR UPDATE OF s;
        IF NOT selected_route.is_active OR EXISTS (
            SELECT 1 FROM route_stop rs JOIN stop s ON s.stop_id = rs.stop_id
            WHERE rs.route_id = NEW.route_id AND NOT s.is_active
        ) OR (SELECT count(*) < 2 OR min(stop_order) <> 0 OR max(stop_order) <> count(*) - 1
              FROM route_stop WHERE route_id = NEW.route_id) THEN
            RAISE EXCEPTION 'A02_ASSIGNMENT_INACTIVE' USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER a02_schedule_assignment_guard_trigger BEFORE INSERT OR UPDATE OF route_id ON schedule
    FOR EACH ROW EXECUTE FUNCTION a02_schedule_assignment_guard();

CREATE FUNCTION a02_route_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.ever_assigned THEN
            RAISE EXCEPTION 'A02_ROUTE_USED' USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;
    IF OLD.ever_assigned AND (NEW.route_code <> OLD.route_code) THEN
        RAISE EXCEPTION 'A02_ROUTE_USED' USING ERRCODE = '23514';
    END IF;
    IF OLD.ever_assigned AND NOT NEW.ever_assigned THEN
        RAISE EXCEPTION 'A02_HISTORY_MONOTONIC' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER a02_route_guard_trigger BEFORE UPDATE OR DELETE ON route
    FOR EACH ROW EXECUTE FUNCTION a02_route_guard();

CREATE FUNCTION a02_stop_guard() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF TG_OP = 'DELETE' THEN
        IF OLD.ever_used THEN
            RAISE EXCEPTION 'A02_STOP_USED' USING ERRCODE = '23514';
        END IF;
        RETURN OLD;
    END IF;
    IF OLD.ever_used AND (NEW.stop_name <> OLD.stop_name OR NEW.address <> OLD.address) THEN
        RAISE EXCEPTION 'A02_STOP_USED' USING ERRCODE = '23514';
    END IF;
    IF OLD.ever_used AND NOT NEW.ever_used THEN
        RAISE EXCEPTION 'A02_HISTORY_MONOTONIC' USING ERRCODE = '23514';
    END IF;
    RETURN NEW;
END $$;
CREATE TRIGGER a02_stop_guard_trigger BEFORE UPDATE OR DELETE ON stop
    FOR EACH ROW EXECUTE FUNCTION a02_stop_guard();
