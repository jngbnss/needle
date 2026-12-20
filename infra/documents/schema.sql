CREATE TABLE IF NOT EXISTS ai.document_chunks (
    id BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    document_id BIGINT NOT NULL CHECK (document_id >= 1),
    document_version INTEGER NOT NULL CHECK (document_version >= 1),
    chunk_order INTEGER NOT NULL CHECK (chunk_order >= 0),
    chunk_text TEXT NOT NULL CHECK (chunk_text ~ '[^[:space:]]'),
    embedding vector(1024) NOT NULL,
    source_location TEXT NOT NULL,
    model_name TEXT NOT NULL,
    UNIQUE (document_id, document_version, chunk_order)
);

CREATE TABLE IF NOT EXISTS ai.document_index_jobs (
    document_id BIGINT NOT NULL,
    document_version INTEGER NOT NULL,
    content_hash VARCHAR(64) NOT NULL,
    chunk_count INTEGER NOT NULL CHECK (chunk_count > 0),
    completed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (document_id, document_version)
);

-- Minimal deletion marker; retains no original text or embedding.
CREATE TABLE IF NOT EXISTS ai.document_tombstones (
 document_id bigint PRIMARY KEY, purged_at timestamptz NOT NULL DEFAULT now()
);
