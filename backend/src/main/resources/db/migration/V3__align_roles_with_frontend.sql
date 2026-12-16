-- Preserve role meaning while adopting the frontend's names.
-- V1/V2 are already applied migrations and must remain unchanged.
ALTER TABLE backend.users DROP CONSTRAINT users_role_valid;
ALTER TABLE backend.users DROP CONSTRAINT users_department_required;

UPDATE backend.users
SET role = CASE role
    WHEN 'SUPER_ADMIN' THEN 'ADMIN'
    WHEN 'ADMIN' THEN 'MANAGER'
    ELSE role
END;

ALTER TABLE backend.users
    ADD CONSTRAINT users_role_valid
        CHECK (role IN ('EMPLOYEE', 'MANAGER', 'ADMIN')),
    ADD CONSTRAINT users_department_required
        CHECK (role = 'ADMIN' OR department_id IS NOT NULL);
