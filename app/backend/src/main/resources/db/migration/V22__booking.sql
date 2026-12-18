CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE booking (
    id                  uuid PRIMARY KEY,
    organization_id     uuid        NOT NULL REFERENCES organization(id),
    department_id       uuid        NOT NULL,
    subject             varchar(64) NOT NULL,
    hub_id              uuid        NOT NULL,
    destination_hub_id  uuid,
    vehicle_id          uuid        NOT NULL REFERENCES vehicle(id),
    vehicle_type        varchar(32) NOT NULL,
    status              text        NOT NULL CHECK (status IN ('CONFIRMED', 'STARTED', 'CANCELLED', 'RELEASED')),
    cancel_reason       text                 CHECK (cancel_reason IS NULL OR cancel_reason IN ('USER', 'PERSON_UNAVAILABLE')),
    start_at            timestamptz NOT NULL,
    end_at              timestamptz NOT NULL,
    quota_end           timestamptz NOT NULL,
    blocked_until       timestamptz NOT NULL,
    no_show_deadline    timestamptz NOT NULL,
    rules_version       bigint      NOT NULL,
    max_duration_min    int         NOT NULL,
    min_battery_pct     int         NOT NULL,
    no_show_min         int         NOT NULL,
    deposit_cents       bigint      NOT NULL,
    deposit_currency    char(3)     NOT NULL,
    client_request_id   varchar(64),
    request_fingerprint char(64),
    created_at          timestamptz NOT NULL DEFAULT now(),
    status_changed_at   timestamptz,
    version             bigint      NOT NULL DEFAULT 0,

    CONSTRAINT fk_booking_hub_org
        FOREIGN KEY (hub_id, organization_id) REFERENCES hub(id, organization_id),
    CONSTRAINT fk_booking_dest_hub_org
        FOREIGN KEY (destination_hub_id, organization_id) REFERENCES hub(id, organization_id),
    CONSTRAINT fk_booking_dept_org
        FOREIGN KEY (department_id, organization_id) REFERENCES department(id, organization_id),
    -- Note: (vehicle_id, organization_id) is intentionally NOT a composite FK because
    -- VehicleService.confirmRemoval sets vehicle.organization_id = NULL.

    CONSTRAINT booking_no_overlap
        EXCLUDE USING gist (vehicle_id WITH =, tstzrange(start_at, blocked_until, '[)') WITH &&)
        WHERE (status IN ('CONFIRMED', 'STARTED')),

    CONSTRAINT booking_interval_ok
        CHECK (end_at > start_at AND blocked_until >= end_at AND quota_end >= start_at AND quota_end <= end_at),
    CONSTRAINT booking_cancel_reason_ok
        CHECK ((status = 'CANCELLED') = (cancel_reason IS NOT NULL)),
    CONSTRAINT booking_status_changed_ok
        CHECK ((status = 'CONFIRMED') = (status_changed_at IS NULL)),
    CONSTRAINT booking_idempotency_pair_ok
        CHECK ((client_request_id IS NULL) = (request_fingerprint IS NULL))
);

CREATE INDEX booking_quota
    ON booking USING gist (department_id, tstzrange(start_at, quota_end, '[)'))
    WHERE status IN ('CONFIRMED', 'STARTED');

CREATE INDEX booking_vehicle_previous
    ON booking (vehicle_id, blocked_until DESC)
    WHERE status IN ('CONFIRMED', 'STARTED');

CREATE INDEX booking_mine
    ON booking (organization_id, subject, start_at DESC);

CREATE UNIQUE INDEX booking_idempotency
    ON booking (organization_id, subject, client_request_id)
    WHERE client_request_id IS NOT NULL;

CREATE INDEX booking_clock
    ON booking (start_at)
    WHERE status = 'CONFIRMED';

ALTER TABLE booking ENABLE ROW LEVEL SECURITY;
ALTER TABLE booking FORCE ROW LEVEL SECURITY;

CREATE POLICY booking_tenant ON booking
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);
