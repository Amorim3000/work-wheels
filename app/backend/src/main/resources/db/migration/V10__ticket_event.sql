-- WW-35: the history of every ticket. Append-only, one row per change, and at most one row per ticket version, so a retried
-- update can never describe the same change twice (AC4). The row is written in the same transaction as the change.
-- priority and blocking are the values after the change; they are NULL only in the OPENED rows back-filled below for tickets
-- that had already changed (their initial values were not kept).
CREATE TABLE ticket_event (
    id               uuid         PRIMARY KEY,
    ticket_id        uuid         NOT NULL REFERENCES maintenance_ticket (id),
    ticket_version   bigint       NOT NULL,
    event_type       varchar(16)  NOT NULL,
    from_status      varchar(16),
    to_status        varchar(16)  NOT NULL,
    actor_subject    varchar(64)  NOT NULL,
    occurred_at      timestamptz  NOT NULL,
    assignee_subject varchar(64),
    priority         varchar(2),
    blocking         boolean,
    CONSTRAINT uq_ticket_event_version UNIQUE (ticket_id, ticket_version),
    CONSTRAINT ck_ticket_event_type CHECK (event_type IN ('OPENED', 'ASSIGNED', 'ESCALATED', 'IN_PROGRESS', 'RESOLVED')),
    CONSTRAINT ck_ticket_event_from CHECK (from_status IS NULL OR from_status IN ('OPEN', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED')),
    CONSTRAINT ck_ticket_event_to CHECK (to_status IN ('OPEN', 'ASSIGNED', 'IN_PROGRESS', 'RESOLVED')),
    CONSTRAINT ck_ticket_event_opened CHECK ((event_type = 'OPENED') = (from_status IS NULL)),
    CONSTRAINT ck_ticket_event_priority CHECK (priority IS NULL OR priority IN ('P1', 'P2', 'P3'))
);

-- A ticket's history is read in version order, which uq_ticket_event_version (ticket_id, ticket_version) already indexes.
-- WW-90 (time to resolve) reads the RESOLVED rows by time.
CREATE INDEX ix_ticket_event_type_time ON ticket_event (event_type, occurred_at);

-- Append-only: history is never rewritten, by the application or by anyone else who connects as an ordinary role.
CREATE FUNCTION ticket_event_append_only() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'ticket_event is append-only' USING ERRCODE = 'restrict_violation';
END;
$$;
CREATE TRIGGER ticket_event_no_change BEFORE UPDATE OR DELETE ON ticket_event
    FOR EACH ROW EXECUTE FUNCTION ticket_event_append_only();

-- W35-D4: tickets opened before this migration get their OPENED row from their creation time and author. Their priority and
-- blocking flag are the initial ones only when the ticket never changed (version 0); earlier assignments had no recorded time
-- and are not invented. maintenance_ticket has FORCE row-level security, which also applies to a schema owner that is not a
-- superuser: without a scope it would see no ticket and back-fill nothing, silently. So the migration takes the operator scope
-- for this transaction only (set_config(..., true) ends with the migration's transaction), and a guard fails the migration if
-- any ticket is still without its OPENED row. The insert runs before row-level security is enabled on ticket_event.
SELECT set_config('app.cross_organization', 'on', true);

INSERT INTO ticket_event (id, ticket_id, ticket_version, event_type, from_status, to_status, actor_subject, occurred_at,
                          assignee_subject, priority, blocking)
SELECT gen_random_uuid(), t.id, 0, 'OPENED', NULL, 'OPEN', t.created_by, t.created_at, NULL,
       CASE WHEN t.version = 0 THEN t.priority END,
       CASE WHEN t.version = 0 THEN t.blocking END
FROM maintenance_ticket t;

DO $$
DECLARE
    missing bigint;
BEGIN
    SELECT count(*) INTO missing
    FROM maintenance_ticket t
    WHERE NOT EXISTS (SELECT 1 FROM ticket_event e WHERE e.ticket_id = t.id AND e.event_type = 'OPENED');
    IF missing > 0 THEN
        RAISE EXCEPTION 'V10 back-fill incomplete: % tickets have no OPENED history row', missing;
    END IF;
END;
$$;

-- ADR 0016: a history row follows its ticket. The EXISTS subquery is itself filtered by the maintenance_ticket policy (V9),
-- like vehicle_attribute follows vehicle (V7).
ALTER TABLE ticket_event ENABLE ROW LEVEL SECURITY;
ALTER TABLE ticket_event FORCE ROW LEVEL SECURITY;
CREATE POLICY ticket_event_tenant ON ticket_event
    USING (EXISTS (SELECT 1 FROM maintenance_ticket t WHERE t.id = ticket_event.ticket_id))
    WITH CHECK (EXISTS (SELECT 1 FROM maintenance_ticket t WHERE t.id = ticket_event.ticket_id));
