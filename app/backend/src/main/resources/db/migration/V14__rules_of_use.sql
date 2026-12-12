-- WW-23: rules of use per client organization (Jira AC2) and the vehicle-type deny-list per department (AC3).
-- The department quota is V13; the hub rule capacity is WW-105's hub.rule_capacity (V12). Flyway number: the stack
-- WW-105 (V12) <- WW-23 (V13, V14) <- WW-86 foundation (V15) <- WW-22 (V16); see specs/WW-23-rules-of-use/foundation.md.

-- One row per client organization. Only the technical domain of FR-007 is checked here (Engineering recommendation);
-- product limits wait on the PO (XD-21). No column defaults: the application writes the values from RuleDefaults,
-- the single source of Table 3.1 (FR-008).
CREATE TABLE use_rules (
    organization_id      uuid        PRIMARY KEY REFERENCES organization (id),
    max_duration_minutes integer     NOT NULL,
    min_battery_percent  integer     NOT NULL,
    turnaround_minutes   integer     NOT NULL,
    no_show_minutes      integer     NOT NULL,
    version              bigint      NOT NULL,
    updated_at           timestamptz NOT NULL,
    updated_by           varchar(64),
    CONSTRAINT ck_use_rules_max_duration CHECK (max_duration_minutes >= 1),
    CONSTRAINT ck_use_rules_min_battery CHECK (min_battery_percent BETWEEN 0 AND 100),
    CONSTRAINT ck_use_rules_turnaround CHECK (turnaround_minutes >= 0),
    CONSTRAINT ck_use_rules_no_show CHECK (no_show_minutes >= 1),
    CONSTRAINT ck_use_rules_version CHECK (version >= 0)
);

-- Backfill: every existing client organization starts at the Table 3.1 defaults (120 min, 20 %, 10 min, 15 min),
-- version 0. These literals are the only copy outside RuleDefaults; FlywayUpgradeIT checks they are equal.
-- The cross-organization scope makes the read independent of row-level security on organization (added later in the
-- stack by WW-22).
SET LOCAL app.cross_organization = 'on';
INSERT INTO use_rules (organization_id, max_duration_minutes, min_battery_percent, turnaround_minutes, no_show_minutes,
                       version, updated_at, updated_by)
SELECT id, 120, 20, 10, 15, 0, now(), NULL FROM organization WHERE kind = 'CLIENT';
SET LOCAL app.cross_organization = 'off';

-- A restriction row can only point at a department of its own organization (README finding F-02): foreign-key checks
-- bypass row-level security, so the composite key is what ties the two organization ids together.
ALTER TABLE department ADD CONSTRAINT uq_department_id_organization UNIQUE (id, organization_id);

-- Deny-list (FR-010/FR-011; Reviewer decision, Pending PO approval RQ-08): a row means the department may NOT use the
-- type; no rows = every type of the fleet catalogue allowed. The type is validated by the service against the fleet
-- catalogue (no CHECK list, so a new type needs no migration).
CREATE TABLE department_vehicle_type_restriction (
    department_id   uuid        NOT NULL,
    organization_id uuid        NOT NULL,
    vehicle_type    varchar(32) NOT NULL,
    CONSTRAINT pk_department_vehicle_type_restriction PRIMARY KEY (department_id, vehicle_type),
    CONSTRAINT fk_restriction_department FOREIGN KEY (department_id, organization_id)
        REFERENCES department (id, organization_id) ON DELETE CASCADE
);

-- Same policy shape as vehicle (V7) and hub (V12): client scope sees its organization's rows, operator or system scope
-- every row, no scope none (fail-closed).
ALTER TABLE use_rules ENABLE ROW LEVEL SECURITY;
ALTER TABLE use_rules FORCE ROW LEVEL SECURITY;
CREATE POLICY use_rules_tenant ON use_rules
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);

ALTER TABLE department_vehicle_type_restriction ENABLE ROW LEVEL SECURITY;
ALTER TABLE department_vehicle_type_restriction FORCE ROW LEVEL SECURITY;
CREATE POLICY department_vehicle_type_restriction_tenant ON department_vehicle_type_restriction
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);
