-- WW-23 (foundation): the configured quota of each department (XD-07). Effective quota =
-- min(quota, F) is computed on read, never stored. The upper bound (quota <= F at the moment of a
-- change, BR2) is the service's, because F lives in fleet.

ALTER TABLE department ADD COLUMN quota integer;

-- Backfill (Engineering recommendation, XD-07): F of the department's organization now, counting
-- every allocated vehicle whatever its state or active flag (XD-02). V7 forces row-level security on
-- the table owner as well, so without the cross-organization scope count(*) FROM vehicle reads 0.
SET LOCAL app.cross_organization = 'on';
UPDATE department d
SET quota = (SELECT count(*) FROM vehicle v WHERE v.organization_id = d.organization_id);
SET LOCAL app.cross_organization = 'off';

ALTER TABLE department
    ALTER COLUMN quota SET NOT NULL,
    ADD CONSTRAINT ck_department_quota CHECK (quota >= 0);
