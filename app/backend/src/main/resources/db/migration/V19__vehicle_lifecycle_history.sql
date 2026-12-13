-- WW-91 (FR-010, FR-011): append-only history of every change of a vehicle's state or activation flag, written in the same
-- transaction as the change. organization_id is the organization at the time of the change (for DEALLOCATED, the one the
-- vehicle leaves, which therefore keeps seeing the row).
CREATE TABLE vehicle_lifecycle_change (
    id              uuid        PRIMARY KEY DEFAULT gen_random_uuid(),
    vehicle_id      uuid        NOT NULL REFERENCES vehicle (id),
    vehicle_version bigint      NOT NULL,
    organization_id uuid,
    changed_at      timestamptz NOT NULL,
    actor_kind      varchar(8)  NOT NULL CHECK (actor_kind IN ('USER', 'SYSTEM')),
    actor_subject   varchar(255),
    ticket_id       uuid,
    cause           varchar(32) NOT NULL,
    from_state      varchar(32),
    to_state        varchar(32) NOT NULL,
    from_active     boolean,
    to_active       boolean     NOT NULL,
    CONSTRAINT uq_vehicle_lifecycle_version UNIQUE (vehicle_id, vehicle_version),
    CONSTRAINT ck_lifecycle_actor CHECK ((actor_kind = 'USER') = (actor_subject IS NOT NULL)),
    CONSTRAINT ck_lifecycle_states CHECK (
        to_state IN ('AVAILABLE', 'RESERVED', 'IN_USE', 'MAINTENANCE', 'RETIRED')
        AND (from_state IS NULL OR from_state IN ('AVAILABLE', 'RESERVED', 'IN_USE', 'MAINTENANCE', 'RETIRED'))),
    CONSTRAINT ck_lifecycle_initial CHECK (
        (cause IN ('REGISTER', 'BASELINE')) = (from_state IS NULL) AND (from_state IS NULL) = (from_active IS NULL)),
    CONSTRAINT ck_lifecycle_real_change CHECK (
        cause IN ('REGISTER', 'BASELINE', 'ALLOCATED', 'DEALLOCATED')
        OR from_state <> to_state OR from_active <> to_active)
);
CREATE INDEX ix_vehicle_lifecycle_organization_time ON vehicle_lifecycle_change (organization_id, changed_at);

-- One BASELINE per existing vehicle with its current values; no earlier history is invented. The migration role may be a
-- non-superuser owner, to which FORCE row-level security on vehicle applies: ask for every row (XD-20).
SET LOCAL app.cross_organization = 'on';
INSERT INTO vehicle_lifecycle_change
    (vehicle_id, vehicle_version, organization_id, changed_at, actor_kind, cause, to_state, to_active)
SELECT id, version, organization_id, now(), 'SYSTEM', 'BASELINE', state, active FROM vehicle;

-- Same policy shape as vehicle (V7, XD-16).
ALTER TABLE vehicle_lifecycle_change ENABLE ROW LEVEL SECURITY;
ALTER TABLE vehicle_lifecycle_change FORCE ROW LEVEL SECURITY;
CREATE POLICY vehicle_lifecycle_change_tenant ON vehicle_lifecycle_change
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);

-- Append-only whatever the grants are.
CREATE FUNCTION vehicle_lifecycle_change_is_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'vehicle_lifecycle_change is append-only';
END $$;
CREATE TRIGGER tr_vehicle_lifecycle_change_append_only
    BEFORE UPDATE OR DELETE ON vehicle_lifecycle_change
    FOR EACH ROW EXECUTE FUNCTION vehicle_lifecycle_change_is_append_only();
