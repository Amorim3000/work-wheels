-- WW-116: maintenance tickets. One table; the status set covers this story (OPEN, ASSIGNED) and the next (IN_PROGRESS, RESOLVED).
-- organization_id is a copy of vehicle.organization_id (NULL for an unallocated vehicle) and, like it (V1), carries no foreign key;
-- the ADR 0016 policy is the same as vehicle_tenant.
CREATE TABLE maintenance_ticket (
    id               uuid         PRIMARY KEY,
    vehicle_id       uuid         NOT NULL REFERENCES vehicle (id),
    organization_id  uuid,
    kind             varchar(16)  NOT NULL,
    priority         varchar(2)   NOT NULL,
    blocking         boolean      NOT NULL,
    fault_category   varchar(40)  NOT NULL,
    description      text         NOT NULL,
    status           varchar(16)  NOT NULL,
    assignee_subject varchar(64),
    created_at       timestamptz  NOT NULL,
    deadline         timestamptz  NOT NULL,
    created_by       varchar(64)  NOT NULL,
    version          bigint       NOT NULL DEFAULT 0,
    CONSTRAINT ck_ticket_kind CHECK (kind IN ('REPAIR', 'RELOCATION', 'RECOVERY')),
    CONSTRAINT ck_ticket_priority CHECK (priority IN ('P1', 'P2', 'P3')),
    CONSTRAINT ck_ticket_status CHECK (status IN ('OPEN', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED')),
    CONSTRAINT ck_ticket_open_unassigned CHECK (status <> 'OPEN' OR assignee_subject IS NULL),
    CONSTRAINT ck_ticket_assigned_has_assignee CHECK (status <> 'ASSIGNED' OR assignee_subject IS NOT NULL),
    CONSTRAINT ck_ticket_deadline CHECK (deadline > created_at)
);

-- BR6: at most one unresolved ticket per vehicle and fault category. The database is the only authority, so two simultaneous
-- requests cannot both insert.
CREATE UNIQUE INDEX uq_ticket_unresolved ON maintenance_ticket (vehicle_id, fault_category) WHERE status <> 'RESOLVED';
CREATE INDEX ix_ticket_status_deadline ON maintenance_ticket (status, deadline);

-- ADR 0016, same policy as vehicle_tenant (V7): operator and system scope see every row, an organization scope only its own,
-- no scope sees nothing.
ALTER TABLE maintenance_ticket ENABLE ROW LEVEL SECURITY;
ALTER TABLE maintenance_ticket FORCE ROW LEVEL SECURITY;
CREATE POLICY maintenance_ticket_tenant ON maintenance_ticket
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);
