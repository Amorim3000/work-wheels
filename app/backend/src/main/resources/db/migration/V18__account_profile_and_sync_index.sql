-- WW-86 (account administration). No table or column is added; V15 (account) and V17 (organization and ADMIN flag) hold
-- everything the story needs.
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
