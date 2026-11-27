-- WW-25: the department an invited user lands in when the inviter names none is an explicit choice, not whichever UUID sorts
-- first. At most one default per organization.
ALTER TABLE department ADD COLUMN is_default boolean NOT NULL DEFAULT false;
CREATE UNIQUE INDEX uq_department_default ON department (organization_id) WHERE is_default;

-- Operator: fleet managers and technicians are invited into Fleet Operations.
UPDATE department SET is_default = true WHERE id = 'b9d0a4dd-3527-4fdd-88e9-9291c503a0f1';

-- Existing client organizations: the 'General' department created with the organization, else the first by name.
UPDATE department d SET is_default = true
WHERE d.id = (
    SELECT c.id FROM department c
    WHERE c.organization_id = d.organization_id
    ORDER BY (c.name = 'General') DESC, c.name
    LIMIT 1)
  AND NOT EXISTS (SELECT 1 FROM department x WHERE x.organization_id = d.organization_id AND x.is_default);
