-- WW-22: row-level security on the organization tables (FR-014, XD-16) and case-insensitive
-- department names (DEC-14). No data is backfilled or changed.

-- DEC-14: unique per organization ignoring case. Existing names that collide only by case would
-- make the index fail; say so explicitly instead of failing on an index name.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM department GROUP BY organization_id, lower(name) HAVING count(*) > 1) THEN
        RAISE EXCEPTION 'V16: department names differing only by case exist in one organization; rename them first';
    END IF;
END $$;
ALTER TABLE department DROP CONSTRAINT uq_department_name;
CREATE UNIQUE INDEX uq_department_name_ci ON department (organization_id, lower(name));

-- Same policy shape as vehicle (V7) and hub (V12): a client scope sees its organization's rows, the
-- operator or system scope every row, no scope none (fail-closed). Membership rows without an
-- organization (ADMIN) are visible only in the cross-organization scope.
ALTER TABLE organization ENABLE ROW LEVEL SECURITY;
ALTER TABLE organization FORCE ROW LEVEL SECURITY;
CREATE POLICY organization_tenant ON organization
    USING (current_setting('app.cross_organization', true) = 'on'
        OR id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR id = NULLIF(current_setting('app.organization_id', true), '')::uuid);

ALTER TABLE department ENABLE ROW LEVEL SECURITY;
ALTER TABLE department FORCE ROW LEVEL SECURITY;
CREATE POLICY department_tenant ON department
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);

ALTER TABLE membership ENABLE ROW LEVEL SECURITY;
ALTER TABLE membership FORCE ROW LEVEL SECURITY;
CREATE POLICY membership_tenant ON membership
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);

ALTER TABLE invitation ENABLE ROW LEVEL SECURITY;
ALTER TABLE invitation FORCE ROW LEVEL SECURITY;
CREATE POLICY invitation_tenant ON invitation
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);
