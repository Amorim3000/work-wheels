-- WW-33: relocation of a vehicle between two hubs of its organization.

-- Transit marker (XD-13): set when the technician starts the relocation, cleared on arrival. It tells "in transit" from
-- "at the operator's location" (both have no current hub). The hub must belong to the vehicle's organization, and a
-- vehicle in transit is at no hub.
ALTER TABLE vehicle ADD COLUMN relocating_to_hub_id uuid;
ALTER TABLE vehicle
    ADD CONSTRAINT fk_vehicle_relocating_to_hub FOREIGN KEY (relocating_to_hub_id, organization_id)
        REFERENCES hub (id, organization_id),
    ADD CONSTRAINT ck_vehicle_transit CHECK (relocating_to_hub_id IS NULL
        OR (organization_id IS NOT NULL AND current_hub_id IS NULL));

-- The route of a RELOCATION ticket. Everything else (vehicle, status, priority, deadline, assignee, history) stays on
-- the ticket. organization_id is the vehicle's organization when the ticket was opened and never changes.
CREATE TABLE relocation_route (
    ticket_id          uuid PRIMARY KEY REFERENCES maintenance_ticket (id),
    organization_id    uuid NOT NULL,
    origin_hub_id      uuid NOT NULL,
    destination_hub_id uuid NOT NULL,
    CONSTRAINT fk_relocation_origin FOREIGN KEY (origin_hub_id, organization_id) REFERENCES hub (id, organization_id),
    CONSTRAINT fk_relocation_destination FOREIGN KEY (destination_hub_id, organization_id)
        REFERENCES hub (id, organization_id),
    CONSTRAINT ck_relocation_route_distinct CHECK (origin_hub_id <> destination_hub_id)
);

CREATE FUNCTION relocation_route_is_immutable() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'relocation_route is immutable';
END $$;
CREATE TRIGGER relocation_route_no_update BEFORE UPDATE ON relocation_route
    FOR EACH ROW EXECUTE FUNCTION relocation_route_is_immutable();

-- ADR 0016, same policy as maintenance_ticket (V9).
ALTER TABLE relocation_route ENABLE ROW LEVEL SECURITY;
ALTER TABLE relocation_route FORCE ROW LEVEL SECURITY;
CREATE POLICY relocation_route_tenant ON relocation_route
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);
