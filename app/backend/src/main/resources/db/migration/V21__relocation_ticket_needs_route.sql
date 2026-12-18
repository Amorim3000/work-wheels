-- WW-33: a RELOCATION ticket without its route can be started and resolved and moves nothing. New tickets of that kind
-- must have their route (same organization) by the end of the transaction that stores them. Only inserts are checked,
-- so tickets opened before V20 keep working as they did.
CREATE FUNCTION relocation_ticket_needs_route() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM relocation_route
                   WHERE ticket_id = NEW.id AND organization_id = NEW.organization_id) THEN
        RAISE EXCEPTION 'relocation ticket needs a route' USING ERRCODE = 'check_violation';
    END IF;
    RETURN NULL;
END $$;
CREATE CONSTRAINT TRIGGER relocation_ticket_has_route AFTER INSERT ON maintenance_ticket
    DEFERRABLE INITIALLY DEFERRED
    FOR EACH ROW WHEN (NEW.kind = 'RELOCATION') EXECUTE FUNCTION relocation_ticket_needs_route();
