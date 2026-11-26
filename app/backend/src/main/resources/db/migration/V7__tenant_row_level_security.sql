-- ADR 0016 safety net: PostgreSQL row-level security on tenant-owned tables, so a forgotten WHERE returns nothing instead of
-- another organization's rows. The application sets two transaction-local settings (TenantTransactionManager):
--   app.cross_organization = 'on'   operator roles and system work (telemetry): every row
--   app.organization_id    = <uuid> organization roles: that organization's rows only
-- With neither set the policy matches no row (fail-closed). FORCE applies the policy to the table owner as well; superusers and
-- BYPASSRLS roles still bypass it, so the application must connect as an ordinary role (see compose.yml, db/init).
-- vehicle.organization_id is NULL for unallocated vehicles: only operator scope sees them.
ALTER TABLE vehicle ENABLE ROW LEVEL SECURITY;
ALTER TABLE vehicle FORCE ROW LEVEL SECURITY;
CREATE POLICY vehicle_tenant ON vehicle
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);

-- Child rows follow their vehicle: the EXISTS subquery is itself filtered by the vehicle policy.
ALTER TABLE vehicle_attribute ENABLE ROW LEVEL SECURITY;
ALTER TABLE vehicle_attribute FORCE ROW LEVEL SECURITY;
CREATE POLICY vehicle_attribute_tenant ON vehicle_attribute
    USING (EXISTS (SELECT 1 FROM vehicle v WHERE v.id = vehicle_attribute.vehicle_id))
    WITH CHECK (EXISTS (SELECT 1 FROM vehicle v WHERE v.id = vehicle_attribute.vehicle_id));
