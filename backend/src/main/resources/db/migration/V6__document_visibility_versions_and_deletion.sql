ALTER TABLE backend.documents
    ADD COLUMN visibility VARCHAR(20) NOT NULL DEFAULT 'COMPANY',
    ADD COLUMN department_id BIGINT,
    ADD COLUMN deleted_at TIMESTAMPTZ,
    ADD COLUMN updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ADD CONSTRAINT documents_visibility_valid CHECK (visibility IN ('COMPANY', 'DEPARTMENT')),
    ADD CONSTRAINT documents_scope_consistent CHECK (
        (visibility = 'COMPANY' AND department_id IS NULL)
        OR (visibility = 'DEPARTMENT' AND department_id IS NOT NULL)),
    ADD CONSTRAINT documents_department_fk FOREIGN KEY (department_id)
        REFERENCES backend.departments(id) ON DELETE RESTRICT;

CREATE INDEX documents_active_scope_idx ON backend.documents(department_id, visibility)
    WHERE deleted_at IS NULL;
