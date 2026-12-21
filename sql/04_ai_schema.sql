-- LearnLoop Phase 4c: Course-scoped RAG (pgvector) & Role-based Agent schema (PostgreSQL)
-- Java LocalDateTime maps to PostgreSQL TIMESTAMP (without time zone).

CREATE TABLE IF NOT EXISTS ai_material_chunk (
    id                 BIGSERIAL    PRIMARY KEY,
    course_id          BIGINT       NOT NULL,
    material_id        BIGINT       NOT NULL,
    material_name      VARCHAR(255) NOT NULL,
    visibility         VARCHAR(16)  NOT NULL DEFAULT 'course' CHECK (visibility IN ('course', 'teacher_only')),
    knowledge_point_id BIGINT,
    page_or_section    VARCHAR(64)  NOT NULL DEFAULT '',
    version            INT          NOT NULL DEFAULT 1,
    chunk_index        INT          NOT NULL,
    content            TEXT         NOT NULL,
    embedding          VECTOR(64)   NOT NULL,
    creator            VARCHAR(64)  NOT NULL DEFAULT '',
    create_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater            VARCHAR(64)  NOT NULL DEFAULT '',
    update_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted            BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_ai_chunk_course_vis ON ai_material_chunk (course_id, visibility) WHERE deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_ai_chunk_material_ver ON ai_material_chunk (course_id, material_id, version);

CREATE TABLE IF NOT EXISTS ai_rag_qa_log (
    id              BIGSERIAL    PRIMARY KEY,
    course_id       BIGINT       NOT NULL,
    user_id         BIGINT       NOT NULL,
    question        TEXT         NOT NULL,
    answer          TEXT         NOT NULL,
    refused         BOOLEAN      NOT NULL DEFAULT FALSE,
    top_score       NUMERIC(6,4) NOT NULL DEFAULT 0,
    cited_chunk_ids TEXT         NOT NULL DEFAULT '',
    citations_json  TEXT         NOT NULL DEFAULT '[]',
    latency_ms      BIGINT       NOT NULL DEFAULT 0,
    creator         VARCHAR(64)  NOT NULL DEFAULT '',
    create_time     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater         VARCHAR(64)  NOT NULL DEFAULT '',
    update_time     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted         BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_ai_qa_log_course_user ON ai_rag_qa_log (course_id, user_id);

CREATE TABLE IF NOT EXISTS ai_agent_draft (
    id             BIGSERIAL    PRIMARY KEY,
    course_id      BIGINT       NOT NULL,
    agent_type     VARCHAR(32)  NOT NULL CHECK (agent_type IN ('TeacherAgent', 'StudentAgent')),
    draft_type     VARCHAR(32)  NOT NULL CHECK (draft_type IN ('TASK_DRAFT', 'EVALUATION_DRAFT', 'LEARNING_SUMMARY', 'PLAN_ADJUSTMENT')),
    owner_user_id  BIGINT       NOT NULL,
    target_ref_id  BIGINT,
    title          VARCHAR(255) NOT NULL DEFAULT '',
    draft_payload  TEXT         NOT NULL,
    final_payload  TEXT         NOT NULL DEFAULT '',
    citations_json TEXT         NOT NULL DEFAULT '[]',
    status         VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'CONFIRMED', 'MODIFIED', 'REJECTED')),
    confirmed_by   BIGINT,
    confirmed_at   TIMESTAMP,
    creator        VARCHAR(64)  NOT NULL DEFAULT '',
    create_time    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater        VARCHAR(64)  NOT NULL DEFAULT '',
    update_time    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted        BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_ai_draft_course_owner ON ai_agent_draft (course_id, owner_user_id);

CREATE TABLE IF NOT EXISTS ai_agent_run_log (
    id            BIGSERIAL    PRIMARY KEY,
    course_id     BIGINT       NOT NULL,
    user_id       BIGINT       NOT NULL,
    agent_type    VARCHAR(32)  NOT NULL,
    tool_name     VARCHAR(64)  NOT NULL,
    input_summary TEXT         NOT NULL DEFAULT '',
    result_status VARCHAR(16)  NOT NULL CHECK (result_status IN ('SUCCESS', 'DENIED', 'FAILED')),
    detail        TEXT         NOT NULL DEFAULT '',
    occurred_at   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    creator       VARCHAR(64)  NOT NULL DEFAULT '',
    create_time   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater       VARCHAR(64)  NOT NULL DEFAULT '',
    update_time   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted       BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_ai_run_log_course ON ai_agent_run_log (course_id, occurred_at);

-- Seed baseline ai permissions (idempotent)
INSERT INTO system_menu (name, permission, type, sort, status)
SELECT v.name, v.permission, 3, v.sort, 0
FROM (VALUES
    ('RAG索引管理',    'ai:rag:index',        60),
    ('RAG课程问答',    'ai:rag:ask',          61),
    ('教师智能体',     'ai:agent:teacher',    62),
    ('学生智能体',     'ai:agent:student',    63),
    ('智能体草案确认', 'ai:agent:confirm',    64)
) AS v(name, permission, sort)
WHERE NOT EXISTS (
    SELECT 1 FROM system_menu m WHERE m.permission = v.permission AND m.deleted = FALSE
);

INSERT INTO system_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM system_role r
JOIN system_menu m ON m.permission IN ('ai:rag:index', 'ai:rag:ask', 'ai:agent:teacher', 'ai:agent:confirm') AND m.deleted = FALSE
WHERE r.code IN ('admin', 'teacher') AND r.deleted = FALSE
ON CONFLICT (role_id, menu_id) WHERE deleted = FALSE DO NOTHING;

INSERT INTO system_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM system_role r
JOIN system_menu m ON m.permission IN ('ai:rag:ask', 'ai:agent:student', 'ai:agent:confirm') AND m.deleted = FALSE
WHERE r.code = 'student' AND r.deleted = FALSE
ON CONFLICT (role_id, menu_id) WHERE deleted = FALSE DO NOTHING;
