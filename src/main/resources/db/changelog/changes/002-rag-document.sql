-- A section groups PDFs; questions are always asked against exactly one section.
CREATE TABLE rag_section
(
    name        VARCHAR(50) PRIMARY KEY,
    description VARCHAR(500),
    created_at  TIMESTAMP NOT NULL DEFAULT now()
);

CREATE TABLE rag_document
(
    id            VARCHAR(36) PRIMARY KEY,
    section       VARCHAR(50)  NOT NULL REFERENCES rag_section (name),
    name          VARCHAR(512) NOT NULL,
    sha256        CHAR(64),
    size_bytes    BIGINT       NOT NULL DEFAULT 0,
    status        VARCHAR(20)  NOT NULL,
    pages         INT          NOT NULL DEFAULT 0,
    chunks_total  INT          NOT NULL DEFAULT 0,
    chunks_stored INT          NOT NULL DEFAULT 0,
    message       TEXT,
    created_at    TIMESTAMP    NOT NULL DEFAULT now(),
    UNIQUE (section, sha256)
);

-- PDF bytes live in their own table so listing documents never loads them.
CREATE TABLE rag_document_content
(
    document_id VARCHAR(36) PRIMARY KEY REFERENCES rag_document (id) ON DELETE CASCADE,
    content     BYTEA NOT NULL
);
