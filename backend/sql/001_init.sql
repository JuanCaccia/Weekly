-- Weekly Cloud Sync Schema (Neon PostgreSQL)
-- Multi-tenant desde el día 1 (user_id) para permitir hot-swap de Auth sin migrar tablas.
-- Idempotente: puede ejecutarse directamente en la consola SQL de Neon.

CREATE TABLE IF NOT EXISTS tasks (
    sync_id           TEXT        NOT NULL,
    user_id           TEXT        NOT NULL,
    title             TEXT        NOT NULL,
    is_completed      BOOLEAN     NOT NULL DEFAULT FALSE,
    priority          TEXT        NULL,
    deadline          TEXT        NULL,     -- ISO-8601 LocalDateTime (ej. 2027-01-04T09:00:00)
    has_time_block    BOOLEAN     NOT NULL DEFAULT FALSE,
    start_time        TEXT        NULL,     -- HH:mm o HH:mm:ss
    end_time          TEXT        NULL,     -- HH:mm o HH:mm:ss (00:00 = fin del día 24:00)
    is_template       BOOLEAN     NOT NULL DEFAULT FALSE,
    day_of_week       INTEGER     NULL,
    reprogrammed_count INTEGER    NOT NULL DEFAULT 0,
    has_collision     BOOLEAN     NOT NULL DEFAULT FALSE,
    is_event          BOOLEAN     NOT NULL DEFAULT FALSE,
    is_important      BOOLEAN     NOT NULL DEFAULT FALSE,
    important_color   TEXT        NULL,
    reminders         JSONB       NOT NULL DEFAULT '[]'::jsonb,
    updated_at        BIGINT      NOT NULL, -- Epoch milliseconds (UTC)
    deleted_at        BIGINT      NULL,     -- Soft-delete epoch ms (NULL = activa)
    PRIMARY KEY (user_id, sync_id)
);

CREATE INDEX IF NOT EXISTS idx_tasks_user_updated
    ON tasks (user_id, updated_at);

CREATE INDEX IF NOT EXISTS idx_tasks_user_template_deadline
    ON tasks (user_id, is_template, deadline)
    WHERE deleted_at IS NULL;

CREATE TABLE IF NOT EXISTS spleet_headers (
    sync_id     TEXT    NOT NULL,
    user_id     TEXT    NOT NULL,
    name        TEXT    NOT NULL,
    updated_at  BIGINT  NOT NULL,
    deleted_at  BIGINT  NULL,
    PRIMARY KEY (user_id, sync_id)
);

CREATE INDEX IF NOT EXISTS idx_spleet_headers_user_updated
    ON spleet_headers (user_id, updated_at);

CREATE TABLE IF NOT EXISTS spleet_tasks (
    sync_id         TEXT    NOT NULL,
    user_id         TEXT    NOT NULL,
    header_sync_id  TEXT    NOT NULL,
    title           TEXT    NOT NULL,
    priority        TEXT    NULL,
    has_time_block  BOOLEAN NOT NULL DEFAULT FALSE,
    start_time      TEXT    NULL,
    end_time        TEXT    NULL,
    day_of_week     INTEGER NOT NULL,
    is_event        BOOLEAN NOT NULL DEFAULT FALSE,
    is_important    BOOLEAN NOT NULL DEFAULT FALSE,
    updated_at      BIGINT  NOT NULL,
    deleted_at      BIGINT  NULL,
    PRIMARY KEY (user_id, sync_id),
    CONSTRAINT fk_spleet_tasks_header
        FOREIGN KEY (user_id, header_sync_id)
        REFERENCES spleet_headers (user_id, sync_id)
        ON DELETE CASCADE
);

CREATE INDEX IF NOT EXISTS idx_spleet_tasks_user_updated
    ON spleet_tasks (user_id, updated_at);

CREATE INDEX IF NOT EXISTS idx_spleet_tasks_header
    ON spleet_tasks (user_id, header_sync_id)
    WHERE deleted_at IS NULL;
