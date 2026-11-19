CREATE EXTENSION IF NOT EXISTS vector;

CREATE TABLE document (
    id            BIGSERIAL PRIMARY KEY,
    name          TEXT NOT NULL UNIQUE,
    content_hash  TEXT NOT NULL,
    index_version INT  NOT NULL,
    size          BIGINT NOT NULL DEFAULT 0,
    created_at    TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE document_chunk (
    id          BIGSERIAL PRIMARY KEY,
    document_id BIGINT NOT NULL REFERENCES document(id) ON DELETE CASCADE,
    content     TEXT NOT NULL,
    section     TEXT,
    page        INT,
    embedding   vector(1024) NOT NULL,
    content_tsv tsvector NOT NULL
);
CREATE INDEX idx_chunk_embedding ON document_chunk USING hnsw (embedding vector_cosine_ops);
CREATE INDEX idx_chunk_tsv ON document_chunk USING gin (content_tsv);

CREATE TABLE conversation (
    id         BIGSERIAL PRIMARY KEY,
    title      TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE TABLE message (
    id              BIGSERIAL PRIMARY KEY,
    conversation_id BIGINT NOT NULL REFERENCES conversation(id) ON DELETE CASCADE,
    role            TEXT NOT NULL,
    content         TEXT NOT NULL,
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

-- 출처 정보를 복사해 두어 재색인(청크 삭제) 후에도 과거 답변의 출처가 남는다.
CREATE TABLE message_source (
    id            BIGSERIAL PRIMARY KEY,
    message_id    BIGINT NOT NULL REFERENCES message(id) ON DELETE CASCADE,
    chunk_id      BIGINT REFERENCES document_chunk(id) ON DELETE SET NULL,
    document_name TEXT NOT NULL,
    section       TEXT,
    page          INT,
    similarity    DOUBLE PRECISION
);
