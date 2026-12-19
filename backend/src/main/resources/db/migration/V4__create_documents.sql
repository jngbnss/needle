CREATE TABLE backend.documents (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    filename VARCHAR(255) NOT NULL,
    content TEXT NOT NULL,
    uploaded_by BIGINT NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT documents_filename_not_blank
        CHECK (btrim(filename) <> ''),

    CONSTRAINT documents_content_not_empty
        CHECK (length(content) > 0),

    CONSTRAINT documents_uploaded_by_fk
        FOREIGN KEY (uploaded_by)
        REFERENCES backend.users (id)
        ON DELETE RESTRICT
);

CREATE INDEX documents_uploaded_by_idx
    ON backend.documents (uploaded_by);
