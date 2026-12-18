CREATE TABLE trip (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    booking_id uuid NOT NULL REFERENCES booking(id),
    subject varchar(64) NOT NULL,
    department_id uuid NOT NULL,
    vehicle_id uuid NOT NULL,
    status text NOT NULL CHECK (status IN ('STARTING','IN_PROGRESS','OVERDUE','COMPLETED','RECOVERED','START_FAILED')),
    start_requested_at timestamptz NOT NULL,
    actual_start timestamptz,
    planned_end timestamptz,
    actual_end timestamptz,
    start_hub_id uuid,
    end_hub_id uuid,
    full_hub_extension_at timestamptz,
    failure_reason text CHECK (failure_reason IS NULL OR failure_reason IN ('PAYMENT_REFUSED','BOOKING_CANCELLED','BOOKING_RELEASED','ACCOUNT_DEACTIVATED','NO_VEHICLE','PAYMENT_UNRESOLVED','ACTIVE_TRIP_EXISTS')),
    version bigint NOT NULL DEFAULT 0,
    CONSTRAINT trip_start_facts CHECK (status <> 'IN_PROGRESS' OR (actual_start IS NOT NULL AND planned_end IS NOT NULL AND start_hub_id IS NOT NULL)),
    CONSTRAINT trip_failure_reason CHECK ((status = 'START_FAILED') = (failure_reason IS NOT NULL)),
    CONSTRAINT trip_completed_facts CHECK (status <> 'COMPLETED' OR (actual_end IS NOT NULL AND end_hub_id IS NOT NULL AND actual_start IS NOT NULL AND actual_end >= actual_start)),
    CONSTRAINT trip_extension_status CHECK (full_hub_extension_at IS NULL OR status IN ('IN_PROGRESS','OVERDUE','COMPLETED','RECOVERED')),
    CONSTRAINT fk_trip_end_hub_org FOREIGN KEY (end_hub_id, organization_id) REFERENCES hub(id, organization_id)
);
CREATE UNIQUE INDEX uq_trip_booking_attempt ON trip(booking_id) WHERE status <> 'START_FAILED';
CREATE UNIQUE INDEX uq_trip_active_vehicle ON trip(vehicle_id) WHERE status IN ('IN_PROGRESS','OVERDUE');
CREATE INDEX trip_overdue_candidates ON trip(status, planned_end) WHERE status IN ('IN_PROGRESS','OVERDUE');
CREATE INDEX trip_subject_started ON trip(subject, actual_start DESC);
CREATE INDEX trip_completed_read ON trip(organization_id, actual_end) WHERE status = 'COMPLETED';
CREATE INDEX trip_booking ON trip(booking_id);
ALTER TABLE trip ENABLE ROW LEVEL SECURITY;
ALTER TABLE trip FORCE ROW LEVEL SECURITY;
CREATE POLICY trip_tenant ON trip
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);

CREATE TABLE ledger_entry (
    id uuid PRIMARY KEY,
    organization_id uuid NOT NULL,
    department_id uuid NOT NULL,
    trip_id uuid NOT NULL,
    kind text NOT NULL CHECK (kind IN ('DEPOSIT_HOLD','DEPOSIT_RELEASE','DEPOSIT_CAPTURE','OVERTIME')),
    idempotency_key varchar(255) NOT NULL UNIQUE,
    amount_cents bigint NOT NULL CHECK (amount_cents > 0),
    currency char(3) NOT NULL,
    payment_method_ref text NOT NULL,
    status text NOT NULL CHECK (status IN ('PENDING','SUCCEEDED','FAILED','CLOSED')),
    provider_ref text,
    provider_status text,
    confirm_requested_at timestamptz,
    lease_owner uuid,
    lease_until timestamptz,
    attempts integer NOT NULL DEFAULT 0 CHECK (attempts >= 0),
    last_error text,
    next_attempt_at timestamptz,
    created_at timestamptz NOT NULL DEFAULT now(),
    settled_at timestamptz,
    CONSTRAINT uq_ledger_trip_kind UNIQUE (trip_id, kind),
    CONSTRAINT ledger_success_has_provider CHECK (status <> 'SUCCEEDED' OR provider_ref IS NOT NULL),
    CONSTRAINT ledger_confirm_has_provider CHECK (confirm_requested_at IS NULL OR provider_ref IS NOT NULL),
    CONSTRAINT ledger_lease_pair CHECK ((lease_owner IS NULL) = (lease_until IS NULL))
);
CREATE INDEX ledger_pending_reconcile ON ledger_entry(next_attempt_at) WHERE status = 'PENDING';
CREATE INDEX ledger_trip ON ledger_entry(trip_id);
ALTER TABLE ledger_entry ENABLE ROW LEVEL SECURITY;
ALTER TABLE ledger_entry FORCE ROW LEVEL SECURITY;
CREATE POLICY ledger_entry_tenant ON ledger_entry
    USING (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid)
    WITH CHECK (current_setting('app.cross_organization', true) = 'on'
        OR organization_id = NULLIF(current_setting('app.organization_id', true), '')::uuid);
