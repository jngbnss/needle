CREATE TABLE backend.departments (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    name VARCHAR(100) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT departments_name_unique UNIQUE (name),
    CONSTRAINT departments_name_not_blank CHECK (btrim(name) <> '')
);

-- Preserve existing users without automatically approving or promoting them.
INSERT INTO backend.departments (name) VALUES ('미배정');

ALTER TABLE backend.users
    ADD COLUMN department_id BIGINT,
    ADD COLUMN status VARCHAR(20) NOT NULL DEFAULT 'PENDING';

UPDATE backend.users
SET department_id = (SELECT id FROM backend.departments WHERE name = '미배정');

ALTER TABLE backend.users DROP CONSTRAINT users_role_valid;
UPDATE backend.users SET role = 'EMPLOYEE' WHERE role IN ('USER', 'ADMIN');
ALTER TABLE backend.users ALTER COLUMN role SET DEFAULT 'EMPLOYEE';

ALTER TABLE backend.users
    ADD CONSTRAINT users_role_valid CHECK (role IN ('EMPLOYEE', 'ADMIN', 'SUPER_ADMIN')),
    ADD CONSTRAINT users_status_valid CHECK (status IN ('PENDING', 'ACTIVE')),
    ADD CONSTRAINT users_department_fk FOREIGN KEY (department_id)
        REFERENCES backend.departments (id) ON DELETE RESTRICT,
    ADD CONSTRAINT users_department_required
        CHECK (role = 'SUPER_ADMIN' OR department_id IS NOT NULL);

CREATE INDEX users_department_idx ON backend.users (department_id);
