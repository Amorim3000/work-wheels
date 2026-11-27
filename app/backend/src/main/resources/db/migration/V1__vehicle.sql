-- WW-25 (US05): global vehicle inventory. organization_id is the allocation (US01) and is independent of state.
CREATE TABLE vehicle (
    id              uuid         PRIMARY KEY,
    identifier      varchar(64)  NOT NULL,
    type            varchar(32)  NOT NULL,
    state           varchar(32)  NOT NULL,
    organization_id uuid,
    version         bigint       NOT NULL,
    CONSTRAINT uq_vehicle_identifier UNIQUE (identifier),
    CONSTRAINT ck_vehicle_state CHECK (state IN ('AVAILABLE', 'RESERVED', 'IN_USE', 'MAINTENANCE', 'RETIRED'))
);

CREATE INDEX ix_vehicle_organization ON vehicle (organization_id);

CREATE TABLE vehicle_attribute (
    vehicle_id      uuid         NOT NULL REFERENCES vehicle (id) ON DELETE CASCADE,
    attribute_name  varchar(32)  NOT NULL,
    attribute_value varchar(120) NOT NULL,
    PRIMARY KEY (vehicle_id, attribute_name)
);
