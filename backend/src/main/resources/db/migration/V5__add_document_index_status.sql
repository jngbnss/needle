ALTER TABLE backend.documents
    ADD COLUMN index_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    ADD COLUMN document_version INTEGER NOT NULL DEFAULT 1,
    ADD COLUMN index_attempt VARCHAR(36),
    ADD COLUMN index_started_at TIMESTAMPTZ,
    ADD COLUMN index_error_code VARCHAR(64);

ALTER TABLE backend.documents
    ADD CONSTRAINT documents_index_status_valid
        CHECK (index_status IN ('PENDING', 'PROCESSING', 'COMPLETED', 'FAILED')),
    ADD CONSTRAINT documents_version_positive
        CHECK (document_version >= 1);
