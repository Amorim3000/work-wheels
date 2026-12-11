-- WW-105: hubs of client organizations, the per-organization margin A of BR23, and each vehicle's current hub (D-05).
-- No data migration: no vehicle has a current hub after this script, and no hub exists.

-- BR23 margin A (Table 3.1 default 0.75). Stored per organization (Reviewer decision); no write path in WW-105.
ALTER TABLE organization
    ADD COLUMN hub_margin numeric(3, 2) NOT NULL DEFAULT 0.75,
    ADD CONSTRAINT ck_organization_hub_margin CHECK (hub_margin > 0 AND hub_margin <= 1);

-- Effective capacity = coalesce(rule_capacity, physical_capacity); computed, never stored (XD-03). Occupancy is the
-- number of vehicles whose current_hub_id is the hub; never stored either (XD-13).
CREATE TABLE hub (
    id                uuid          PRIMARY KEY,
    organization_id   uuid          NOT NULL REFERENCES organization (id),
    name              varchar(120)  NOT NULL,
    location          varchar(200)  NOT NULL,
    latitude          numeric(8, 6) NOT NULL,
    longitude         numeric(9, 6) NOT NULL,
    physical_capacity integer       NOT NULL,
    rule_capacity     integer,
    version           bigint        NOT NULL DEFAULT 0,
    created_at        timestamptz   NOT NULL DEFAULT now(),
    CONSTRAINT uq_hub_id_organization UNIQUE (id, organization_id),
    CONSTRAINT ck_hub_latitude CHECK (latitude BETWEEN -90 AND 90),
    CONSTRAINT ck_hub_longitude CHECK (longitude BETWEEN -180 AND 180),
    CONSTRAINT ck_hub_physical_capacity CHECK (physical_capacity >= 1),
    -- I4. The application refuses a rule above physical first (RULE_ABOVE_PHYSICAL); this is the backstop.
    CONSTRAINT ck_hub_rule_capacity CHECK (rule_capacity IS NULL OR (rule_capacity >= 0 AND rule_capacity <= physical_capacity))
);
-- Names are unique per organization, case-insensitively; the same name may exist in another organization.
CREATE UNIQUE INDEX uq_hub_name_ci ON hub (organization_id, lower(name));

-- Same policy as vehicle (V7, ADR 0016): client scope sees its organization's hubs, operator/system scope all, no scope none.
ALTER TABLE hub ENABLE ROW LEVEL SECURITY;
ALTER TABLE hub FORCE ROW LEVEL SECURITY;
CREATE POLICY hub_tenant ON hub
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);

-- D-05: NULL = in a trip, in relocation transit or at the operator's location.
ALTER TABLE vehicle ADD COLUMN current_hub_id uuid;
CREATE INDEX ix_vehicle_current_hub ON vehicle (current_hub_id);
-- I3: a vehicle at a hub is at a hub of the organization it is allocated to. MATCH SIMPLE skips the foreign key when
-- organization_id is NULL, so the CHECK forbids a hub for an unallocated vehicle. Consequence for WW-13: a vehicle
-- must leave its hub before its allocation changes.
ALTER TABLE vehicle
    ADD CONSTRAINT fk_vehicle_current_hub FOREIGN KEY (current_hub_id, organization_id) REFERENCES hub (id, organization_id),
    ADD CONSTRAINT ck_vehicle_hub_requires_allocation CHECK (current_hub_id IS NULL OR organization_id IS NOT NULL);
