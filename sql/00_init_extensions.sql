-- LearnLoop PostgreSQL + pgvector initialization script
-- Executed automatically by docker-compose on first database creation,
-- or manually via: psql -U <user> -d <db> -f sql/00_init_extensions.sql

-- Enable pgvector for course-scoped RAG embeddings
CREATE EXTENSION IF NOT EXISTS vector;

-- Conventions:
-- 1. All business tables use PostgreSQL native types (BIGINT/BIGSERIAL, TIMESTAMP, BOOLEAN, JSONB, VECTOR).
-- 2. Base audit columns aligned with BaseEntity (Java LocalDateTime maps to PostgreSQL TIMESTAMP, not TIMESTAMPTZ):
--      creator     VARCHAR(64)  DEFAULT ''
--      create_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
--      updater     VARCHAR(64)  DEFAULT ''
--      update_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP
--      deleted     BOOLEAN      NOT NULL DEFAULT FALSE
