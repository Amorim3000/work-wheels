-- WW-22 (follow-up fix requested in the WW-86 session): invariants the shared role-change service
-- relies on, enforced by the database so that no writer (invitation binding, admin provisioning,
-- seed, a future module) can break them.
--   1. One organization per account (ADR 0016 amendment; WW86-D08): every membership with an
--      organization carries the organization of its account (composite foreign key).
--   2. Operator roles (FLEET_MANAGER, TECHNICIAN) only in the operator organization, client roles
--      (CLIENT_MANAGER, EMPLOYEE) only in a client organization, ADMIN in none.
--   3. ADMIN is never held by an account of a client organization (ADR 0014: ADMIN is a separate
--      platform assignment). account.holds_admin mirrors the ADMIN membership, because a client
--      scope cannot see that row (it has no organization) and the service must still refuse it.
-- Foreign-key checks bypass row-level security; the trigger reads account (no RLS) and the
-- organization of the row being written, which every scope allowed to write that row can see.

ALTER TABLE account ADD COLUMN organization_id uuid REFERENCES organization (id);
ALTER TABLE account ADD COLUMN holds_admin boolean NOT NULL DEFAULT false;

SET LOCAL app.cross_organization = 'on';

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM membership WHERE organization_id IS NOT NULL
               GROUP BY subject HAVING count(DISTINCT organization_id) > 1) THEN
        RAISE EXCEPTION 'V17: an account holds memberships in two organizations; fix the data first';
    END IF;
    IF EXISTS (SELECT 1 FROM membership m JOIN organization o ON o.id = m.organization_id
               WHERE (m.role IN ('FLEET_MANAGER', 'TECHNICIAN')) <> (o.kind = 'OPERATOR')) THEN
        RAISE EXCEPTION 'V17: a role is held in the wrong kind of organization; fix the data first';
    END IF;
    IF EXISTS (SELECT 1 FROM membership WHERE role = 'ADMIN' AND organization_id IS NOT NULL) THEN
        RAISE EXCEPTION 'V17: an ADMIN membership has an organization; fix the data first';
    END IF;
END $$;

UPDATE account a SET organization_id = m.organization_id
FROM (SELECT DISTINCT subject, organization_id FROM membership WHERE organization_id IS NOT NULL) m
WHERE m.subject = a.subject;
UPDATE account a SET holds_admin = true
WHERE EXISTS (SELECT 1 FROM membership m WHERE m.subject = a.subject AND m.role = 'ADMIN');

DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM account a JOIN organization o ON o.id = a.organization_id
               WHERE a.holds_admin AND o.kind <> 'OPERATOR') THEN
        RAISE EXCEPTION 'V17: an ADMIN account belongs to a client organization; fix the data first';
    END IF;
END $$;

SET LOCAL app.cross_organization = 'off';

ALTER TABLE account ADD CONSTRAINT uq_account_subject_organization UNIQUE (subject, organization_id);
ALTER TABLE membership ADD CONSTRAINT fk_membership_account_organization
    FOREIGN KEY (subject, organization_id) REFERENCES account (subject, organization_id);

CREATE FUNCTION membership_account_rules() RETURNS trigger LANGUAGE plpgsql AS $$
DECLARE
    org_kind varchar;
    account_org uuid;
    account_admin boolean;
BEGIN
    IF NEW.role = 'ADMIN' THEN
        IF NEW.organization_id IS NOT NULL THEN
            RAISE EXCEPTION 'ADMIN has no organization' USING ERRCODE = '23514';
        END IF;
        UPDATE account SET holds_admin = true WHERE subject = NEW.subject AND NOT holds_admin;
    ELSE
        IF NEW.organization_id IS NULL THEN
            RAISE EXCEPTION 'role % needs an organization', NEW.role USING ERRCODE = '23514';
        END IF;
        -- An organization the scope cannot see is refused by the row-level-security check that
        -- follows this trigger (same predicate), so only a visible one is checked here.
        SELECT kind INTO org_kind FROM organization WHERE id = NEW.organization_id;
        IF org_kind IS NOT NULL
           AND (NEW.role IN ('FLEET_MANAGER', 'TECHNICIAN')) <> (org_kind = 'OPERATOR') THEN
            RAISE EXCEPTION 'role % does not belong to organization %', NEW.role, NEW.organization_id
                USING ERRCODE = '23514';
        END IF;
        -- First membership of the account: the account takes its organization, for good.
        UPDATE account SET organization_id = NEW.organization_id
        WHERE subject = NEW.subject AND organization_id IS NULL;
    END IF;
    SELECT a.organization_id, a.holds_admin INTO account_org, account_admin
    FROM account a WHERE a.subject = NEW.subject;
    IF account_admin AND account_org IS NOT NULL THEN
        SELECT kind INTO org_kind FROM organization WHERE id = account_org;
        IF org_kind IS DISTINCT FROM 'OPERATOR' THEN
            RAISE EXCEPTION 'an ADMIN account cannot belong to a client organization'
                USING ERRCODE = '23514';
        END IF;
    END IF;
    RETURN NEW;
END $$;

CREATE TRIGGER membership_account_rules BEFORE INSERT OR UPDATE ON membership
    FOR EACH ROW EXECUTE FUNCTION membership_account_rules();

CREATE FUNCTION membership_admin_removed() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    UPDATE account SET holds_admin = false WHERE subject = OLD.subject;
    RETURN OLD;
END $$;

CREATE TRIGGER membership_admin_removed AFTER DELETE ON membership
    FOR EACH ROW WHEN (OLD.role = 'ADMIN') EXECUTE FUNCTION membership_admin_removed();
