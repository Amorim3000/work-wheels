-- WW-86 (account administration). V15 holds the account, V17 adds the organization and current ADMIN flag; V18 also records whether ADMIN was ever granted (revocation safety).
-- The persistent grant history prevents a stale Authentik token from silently recreating a revoked ADMIN membership.
--
-- 1. Q16, proposal A (open, owner WW-85 with WW-86): the admin list shows the e-mail of an account from a verified source.
--    For accounts created before this story, the only verified e-mail the database holds is the one of the invitation the
--    account accepted (the token's e-mail had to match it at binding). Later sign-ins refresh name and e-mail.
-- 2. The identity-synchronization retry reads only the few PENDING accounts: a partial index keeps that read small.
SET LOCAL app.cross_organization = 'on';
UPDATE account a SET email = i.email
FROM (SELECT DISTINCT ON (accepted_subject) accepted_subject, email
      FROM invitation WHERE status = 'ACCEPTED' AND accepted_subject IS NOT NULL
      ORDER BY accepted_subject, created_at DESC) i
WHERE i.accepted_subject = a.subject AND a.email IS NULL;
SET LOCAL app.cross_organization = 'off';

CREATE INDEX ix_account_idp_sync_pending ON account (idp_last_attempt_at) WHERE idp_sync = 'PENDING';

-- A former ADMIN is not a current ADMIN, but a stale Authentik group claim must not
-- re-provision that role after local revocation (PO Q12 / D01, 17 Dec 2026).
-- This flag is deliberately different from V17's holds_admin, which the DELETE trigger clears.
ALTER TABLE account ADD COLUMN admin_ever_granted boolean NOT NULL DEFAULT false;
UPDATE account SET admin_ever_granted = true WHERE holds_admin;

CREATE FUNCTION membership_admin_grant_history() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    UPDATE account SET admin_ever_granted = true
    WHERE subject = NEW.subject AND NOT admin_ever_granted;
    RETURN NEW;
END $$;

CREATE TRIGGER membership_admin_grant_history AFTER INSERT OR UPDATE OF role ON membership
    FOR EACH ROW WHEN (NEW.role = 'ADMIN') EXECUTE FUNCTION membership_admin_grant_history();
