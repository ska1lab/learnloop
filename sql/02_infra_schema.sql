-- LearnLoop Phase 4a: Infra module schema (PostgreSQL)
-- Java LocalDateTime maps to PostgreSQL TIMESTAMP (without time zone).

CREATE TABLE IF NOT EXISTS infra_file (
    id            BIGSERIAL    PRIMARY KEY,
    course_id     BIGINT,
    uploader_id   BIGINT       NOT NULL,
    original_name VARCHAR(255) NOT NULL,
    storage_path  VARCHAR(512) NOT NULL,
    storage_type  VARCHAR(32)  NOT NULL DEFAULT 'local',
    content_type  VARCHAR(128) NOT NULL DEFAULT 'application/octet-stream',
    size_bytes    BIGINT       NOT NULL,
    sha256        VARCHAR(64)  NOT NULL DEFAULT '',
    creator       VARCHAR(64)  NOT NULL DEFAULT '',
    create_time   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater       VARCHAR(64)  NOT NULL DEFAULT '',
    update_time   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted       BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_infra_file_course_id ON infra_file (course_id);
CREATE INDEX IF NOT EXISTS idx_infra_file_uploader_id ON infra_file (uploader_id);

CREATE TABLE IF NOT EXISTS infra_audit_log (
    id          BIGSERIAL    PRIMARY KEY,
    user_id     BIGINT,
    username    VARCHAR(64)  NOT NULL DEFAULT '',
    action      VARCHAR(64)  NOT NULL,
    resource    VARCHAR(255) NOT NULL DEFAULT '',
    course_id   BIGINT,
    result      VARCHAR(16)  NOT NULL CHECK (result IN ('SUCCESS', 'DENIED', 'FAILED')),
    detail      TEXT         NOT NULL DEFAULT '',
    ip          VARCHAR(64)  NOT NULL DEFAULT '',
    user_agent  VARCHAR(255) NOT NULL DEFAULT '',
    occurred_at TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    creator     VARCHAR(64)  NOT NULL DEFAULT '',
    create_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater     VARCHAR(64)  NOT NULL DEFAULT '',
    update_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_infra_audit_log_user_id ON infra_audit_log (user_id);
CREATE INDEX IF NOT EXISTS idx_infra_audit_log_result ON infra_audit_log (result);
CREATE INDEX IF NOT EXISTS idx_infra_audit_log_occurred_at ON infra_audit_log (occurred_at);

CREATE TABLE IF NOT EXISTS infra_ai_model_config (
    id                BIGSERIAL    PRIMARY KEY,
    name              VARCHAR(64)  NOT NULL,
    model_type        VARCHAR(16)  NOT NULL CHECK (model_type IN ('chat', 'embedding', 'rerank')),
    provider          VARCHAR(32)  NOT NULL DEFAULT 'openai-compatible',
    base_url          VARCHAR(255) NOT NULL,
    model_name        VARCHAR(128) NOT NULL,
    api_key_encrypted TEXT         NOT NULL DEFAULT '',
    api_key_masked    VARCHAR(64)  NOT NULL DEFAULT '',
    api_key_env_var   VARCHAR(64)  NOT NULL DEFAULT '',
    enabled           BOOLEAN      NOT NULL DEFAULT TRUE,
    is_default        BOOLEAN      NOT NULL DEFAULT FALSE,
    remark            VARCHAR(255) NOT NULL DEFAULT '',
    creator           VARCHAR(64)  NOT NULL DEFAULT '',
    create_time       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater           VARCHAR(64)  NOT NULL DEFAULT '',
    update_time       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted           BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_infra_ai_model_type ON infra_ai_model_config (model_type);

-- Seed baseline infra permissions (idempotent)
INSERT INTO system_menu (name, permission, type, sort, status)
SELECT v.name, v.permission, 3, v.sort, 0
FROM (VALUES
    ('文件上传',       'infra:file:upload',      20),
    ('文件下载',       'infra:file:download',    21),
    ('文件删除',       'infra:file:delete',      22),
    ('审计日志查询',   'infra:audit:query',      23),
    ('AI模型查询',     'infra:ai-model:query',   24),
    ('AI模型管理',     'infra:ai-model:manage',  25)
) AS v(name, permission, sort)
WHERE NOT EXISTS (
    SELECT 1 FROM system_menu m WHERE m.permission = v.permission AND m.deleted = FALSE
);

-- admin: all infra permissions
INSERT INTO system_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM system_role r
JOIN system_menu m ON m.permission LIKE 'infra:%' AND m.deleted = FALSE
WHERE r.code = 'admin' AND r.deleted = FALSE
ON CONFLICT (role_id, menu_id) WHERE deleted = FALSE DO NOTHING;

-- teacher: upload/download files
INSERT INTO system_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM system_role r
JOIN system_menu m ON m.permission IN ('infra:file:upload', 'infra:file:download') AND m.deleted = FALSE
WHERE r.code = 'teacher' AND r.deleted = FALSE
ON CONFLICT (role_id, menu_id) WHERE deleted = FALSE DO NOTHING;

-- student: download files
INSERT INTO system_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM system_role r
JOIN system_menu m ON m.permission IN ('infra:file:download') AND m.deleted = FALSE
WHERE r.code = 'student' AND r.deleted = FALSE
ON CONFLICT (role_id, menu_id) WHERE deleted = FALSE DO NOTHING;
