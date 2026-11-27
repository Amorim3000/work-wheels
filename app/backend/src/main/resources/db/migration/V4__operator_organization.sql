-- Required operator configuration, independent of the development seed: the Work Wheels operator organization and its
-- departments. The ids are fixed so the seed and the tests refer to the same rows. Idempotent: databases seeded before this
-- migration already hold these rows.
INSERT INTO organization (id, name, kind) VALUES ('bf1e5b18-4b4e-42df-874e-899838608531', 'Work Wheels', 'OPERATOR')
ON CONFLICT DO NOTHING;
INSERT INTO department (id, organization_id, name) VALUES
    ('b9d0a4dd-3527-4fdd-88e9-9291c503a0f1', 'bf1e5b18-4b4e-42df-874e-899838608531', 'Fleet Operations'),
    ('0a5b6f0e-3a0c-4b0f-8f55-2c3d6b2f7a01', 'bf1e5b18-4b4e-42df-874e-899838608531', 'Field Service')
ON CONFLICT DO NOTHING;
