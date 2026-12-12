-- WW-86 (foundation, "account status"): one local account per Authentik subject. Status belongs to
-- the account, not to memberships; memberships, bookings and history are never deleted. No tenant
-- column, so no row-level security (XD-16): read by the role gate and the admin routes. It is the
-- first row of the XD-17 lock order (account -> membership -> organization -> ...).
CREATE TABLE account (
    subject             varchar(64)  PRIMARY KEY,
    status              varchar(16)  NOT NULL DEFAULT 'ACTIVE',
    email               varchar(254),
    display_name        varchar(200),
    deactivated_at      timestamptz,
    deactivated_by      varchar(64),
    idp_sync            varchar(16)  NOT NULL DEFAULT 'NONE',
    idp_attempts        integer      NOT NULL DEFAULT 0,
    idp_last_attempt_at timestamptz,
    idp_last_error      varchar(64),
    version             bigint       NOT NULL DEFAULT 0,
    created_at          timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT ck_account_status CHECK (status IN ('ACTIVE', 'DEACTIVATED')),
    CONSTRAINT ck_account_idp_sync CHECK (idp_sync IN ('NONE', 'PENDING', 'DONE')),
    CONSTRAINT ck_account_deactivation CHECK ((status = 'DEACTIVATED') = (deactivated_at IS NOT NULL))
);

-- Backfill: every subject that already holds a membership gets an ACTIVE account. The
-- cross-organization setting is set first, as XD-20 requires of every backfill: once membership
-- has row-level security (WW-22) a backfill without it would read no rows.
SET LOCAL app.cross_organization = 'on';
INSERT INTO account (subject) SELECT DISTINCT subject FROM membership;
SET LOCAL app.cross_organization = 'off';

-- Engineering recommendation (WW-86 foundation): no membership without its account, so the lock
-- target of placements, role changes and deactivation always exists. Provisioning inserts the
-- account first, in the same transaction.
ALTER TABLE membership
    ADD CONSTRAINT fk_membership_account FOREIGN KEY (subject) REFERENCES account (subject);
