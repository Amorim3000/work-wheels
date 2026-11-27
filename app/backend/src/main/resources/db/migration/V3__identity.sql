-- WW-25 identity: organizations, departments, memberships keyed by the stable Authentik `sub`, and role invitations.
-- Authentik owns credentials; this schema only relates an identity to an organization and a role.
CREATE TABLE organization (
    id         uuid         PRIMARY KEY,
    name       varchar(120) NOT NULL,
    kind       varchar(16)  NOT NULL,
    created_at timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT uq_organization_name UNIQUE (name),
    CONSTRAINT ck_organization_kind CHECK (kind IN ('OPERATOR', 'CLIENT'))
);

CREATE TABLE department (
    id              uuid         PRIMARY KEY,
    organization_id uuid         NOT NULL REFERENCES organization (id),
    name            varchar(120) NOT NULL,
    CONSTRAINT uq_department_name UNIQUE (organization_id, name)
);

CREATE TABLE membership (
    subject         varchar(64) PRIMARY KEY,
    role            varchar(32) NOT NULL,
    organization_id uuid REFERENCES organization (id),
    department_id   uuid REFERENCES department (id),
    created_at      timestamptz NOT NULL DEFAULT now(),
    CONSTRAINT ck_membership_role CHECK (role IN ('ADMIN', 'FLEET_MANAGER', 'CLIENT_MANAGER', 'EMPLOYEE', 'TECHNICIAN'))
);

CREATE TABLE invitation (
    id                     uuid         PRIMARY KEY,
    authentik_invitation   uuid         NOT NULL,
    email                  varchar(254) NOT NULL,
    role                   varchar(32)  NOT NULL,
    organization_id        uuid REFERENCES organization (id),
    department_id          uuid REFERENCES department (id),
    invited_by             varchar(64)  NOT NULL,
    status                 varchar(16)  NOT NULL,
    expires_at             timestamptz  NOT NULL,
    accepted_subject       varchar(64),
    created_at             timestamptz  NOT NULL DEFAULT now(),
    CONSTRAINT ck_invitation_status CHECK (status IN ('PENDING', 'ACCEPTED', 'REVOKED'))
);
CREATE UNIQUE INDEX uq_invitation_pending_email ON invitation (lower(email)) WHERE status = 'PENDING';
