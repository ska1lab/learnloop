-- LearnLoop Phase 4b: Course loop & knowledge-point schema (PostgreSQL)
-- Java LocalDateTime maps to PostgreSQL TIMESTAMP (without time zone).

CREATE TABLE IF NOT EXISTS course (
    id          BIGSERIAL    PRIMARY KEY,
    code        VARCHAR(64)  NOT NULL,
    name        VARCHAR(128) NOT NULL,
    description TEXT         NOT NULL DEFAULT '',
    term        VARCHAR(32)  NOT NULL DEFAULT '',
    teacher_id  BIGINT       NOT NULL,
    status      SMALLINT     NOT NULL DEFAULT 0,
    creator     VARCHAR(64)  NOT NULL DEFAULT '',
    create_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater     VARCHAR(64)  NOT NULL DEFAULT '',
    update_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_course_code ON course (code) WHERE deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_course_teacher_id ON course (teacher_id);

CREATE TABLE IF NOT EXISTS course_member (
    id          BIGSERIAL    PRIMARY KEY,
    course_id   BIGINT       NOT NULL,
    user_id     BIGINT       NOT NULL,
    member_role VARCHAR(16)  NOT NULL CHECK (member_role IN ('teacher', 'student')),
    creator     VARCHAR(64)  NOT NULL DEFAULT '',
    create_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater     VARCHAR(64)  NOT NULL DEFAULT '',
    update_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_course_member ON course_member (course_id, user_id) WHERE deleted = FALSE;
CREATE INDEX IF NOT EXISTS idx_course_member_user_id ON course_member (user_id);

CREATE TABLE IF NOT EXISTS knowledge_point (
    id          BIGSERIAL    PRIMARY KEY,
    course_id   BIGINT       NOT NULL,
    parent_id   BIGINT       NOT NULL DEFAULT 0,
    name        VARCHAR(128) NOT NULL,
    code        VARCHAR(64)  NOT NULL DEFAULT '',
    description TEXT         NOT NULL DEFAULT '',
    sort        INT          NOT NULL DEFAULT 0,
    creator     VARCHAR(64)  NOT NULL DEFAULT '',
    create_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater     VARCHAR(64)  NOT NULL DEFAULT '',
    update_time TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_knowledge_point_course_id ON knowledge_point (course_id);

CREATE TABLE IF NOT EXISTS course_material (
    id                 BIGSERIAL    PRIMARY KEY,
    course_id          BIGINT       NOT NULL,
    knowledge_point_id BIGINT,
    file_id            BIGINT,
    title              VARCHAR(255) NOT NULL,
    content_text       TEXT         NOT NULL DEFAULT '',
    visibility         VARCHAR(16)  NOT NULL DEFAULT 'course' CHECK (visibility IN ('course', 'teacher_only')),
    index_status       VARCHAR(16)  NOT NULL DEFAULT 'PENDING' CHECK (index_status IN ('PENDING', 'INDEXING', 'READY', 'FAILED')),
    version            INT          NOT NULL DEFAULT 1,
    uploader_id        BIGINT       NOT NULL,
    creator            VARCHAR(64)  NOT NULL DEFAULT '',
    create_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater            VARCHAR(64)  NOT NULL DEFAULT '',
    update_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted            BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_course_material_course_id ON course_material (course_id);

CREATE TABLE IF NOT EXISTS course_task (
    id                 BIGSERIAL    PRIMARY KEY,
    course_id          BIGINT       NOT NULL,
    knowledge_point_id BIGINT,
    title              VARCHAR(255) NOT NULL,
    description        TEXT         NOT NULL DEFAULT '',
    status             VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'PUBLISHED', 'CLOSED')),
    due_time           TIMESTAMP,
    publisher_id       BIGINT,
    published_at       TIMESTAMP,
    creator            VARCHAR(64)  NOT NULL DEFAULT '',
    create_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater            VARCHAR(64)  NOT NULL DEFAULT '',
    update_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted            BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_course_task_course_id ON course_task (course_id);

CREATE TABLE IF NOT EXISTS task_submission (
    id                 BIGSERIAL    PRIMARY KEY,
    course_id          BIGINT       NOT NULL,
    task_id            BIGINT       NOT NULL,
    student_id         BIGINT       NOT NULL,
    content            TEXT         NOT NULL DEFAULT '',
    attachment_file_id BIGINT,
    status             VARCHAR(16)  NOT NULL DEFAULT 'SUBMITTED' CHECK (status IN ('SUBMITTED', 'GRADED')),
    submitted_at       TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    creator            VARCHAR(64)  NOT NULL DEFAULT '',
    create_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater            VARCHAR(64)  NOT NULL DEFAULT '',
    update_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted            BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_task_submission_course_task ON task_submission (course_id, task_id);
CREATE INDEX IF NOT EXISTS idx_task_submission_student ON task_submission (course_id, student_id);

CREATE TABLE IF NOT EXISTS evaluation (
    id            BIGSERIAL    PRIMARY KEY,
    course_id     BIGINT       NOT NULL,
    task_id       BIGINT       NOT NULL,
    submission_id BIGINT       NOT NULL,
    student_id    BIGINT       NOT NULL,
    teacher_id    BIGINT       NOT NULL,
    score         NUMERIC(5,2),
    feedback      TEXT         NOT NULL DEFAULT '',
    status        VARCHAR(16)  NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT', 'CONFIRMED')),
    confirmed_at  TIMESTAMP,
    creator       VARCHAR(64)  NOT NULL DEFAULT '',
    create_time   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater       VARCHAR(64)  NOT NULL DEFAULT '',
    update_time   TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted       BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_evaluation_course_student ON evaluation (course_id, student_id);

CREATE TABLE IF NOT EXISTS note (
    id                 BIGSERIAL    PRIMARY KEY,
    course_id          BIGINT       NOT NULL,
    knowledge_point_id BIGINT,
    owner_id           BIGINT       NOT NULL,
    title              VARCHAR(255) NOT NULL,
    content            TEXT         NOT NULL DEFAULT '',
    creator            VARCHAR(64)  NOT NULL DEFAULT '',
    create_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater            VARCHAR(64)  NOT NULL DEFAULT '',
    update_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted            BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_note_course_owner ON note (course_id, owner_id);

CREATE TABLE IF NOT EXISTS wrong_question (
    id                 BIGSERIAL    PRIMARY KEY,
    course_id          BIGINT       NOT NULL,
    knowledge_point_id BIGINT,
    owner_id           BIGINT       NOT NULL,
    question           TEXT         NOT NULL,
    wrong_answer       TEXT         NOT NULL DEFAULT '',
    correct_answer     TEXT         NOT NULL DEFAULT '',
    analysis           TEXT         NOT NULL DEFAULT '',
    creator            VARCHAR(64)  NOT NULL DEFAULT '',
    create_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater            VARCHAR(64)  NOT NULL DEFAULT '',
    update_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted            BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_wrong_question_course_owner ON wrong_question (course_id, owner_id);

CREATE TABLE IF NOT EXISTS study_plan (
    id                       BIGSERIAL    PRIMARY KEY,
    course_id                BIGINT       NOT NULL,
    student_id               BIGINT       NOT NULL,
    title                    VARCHAR(255) NOT NULL,
    goal                     TEXT         NOT NULL DEFAULT '',
    available_hours_per_week INT          NOT NULL DEFAULT 6,
    status                   VARCHAR(16)  NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE', 'ARCHIVED')),
    creator                  VARCHAR(64)  NOT NULL DEFAULT '',
    create_time              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater                  VARCHAR(64)  NOT NULL DEFAULT '',
    update_time              TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted                  BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_study_plan_course_student ON study_plan (course_id, student_id);

CREATE TABLE IF NOT EXISTS plan_item (
    id                 BIGSERIAL    PRIMARY KEY,
    course_id          BIGINT       NOT NULL,
    plan_id            BIGINT       NOT NULL,
    knowledge_point_id BIGINT,
    task_id            BIGINT,
    title              VARCHAR(255) NOT NULL,
    planned_date       DATE,
    estimated_minutes  INT          NOT NULL DEFAULT 30,
    status             VARCHAR(16)  NOT NULL DEFAULT 'TODO' CHECK (status IN ('TODO', 'DONE', 'SKIPPED')),
    creator            VARCHAR(64)  NOT NULL DEFAULT '',
    create_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater            VARCHAR(64)  NOT NULL DEFAULT '',
    update_time        TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted            BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_plan_item_plan_id ON plan_item (plan_id);

CREATE TABLE IF NOT EXISTS plan_adjustment_log (
    id              BIGSERIAL    PRIMARY KEY,
    course_id       BIGINT       NOT NULL,
    plan_id         BIGINT       NOT NULL,
    student_id      BIGINT       NOT NULL,
    trigger_reason  TEXT         NOT NULL,
    before_snapshot TEXT         NOT NULL DEFAULT '',
    after_snapshot  TEXT         NOT NULL DEFAULT '',
    status          VARCHAR(16)  NOT NULL DEFAULT 'PROPOSED' CHECK (status IN ('PROPOSED', 'ACCEPTED', 'MODIFIED', 'REJECTED')),
    confirmed_at    TIMESTAMP,
    creator         VARCHAR(64)  NOT NULL DEFAULT '',
    create_time     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater         VARCHAR(64)  NOT NULL DEFAULT '',
    update_time     TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted         BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_plan_adj_course_student ON plan_adjustment_log (course_id, student_id);

-- Seed baseline course permissions (idempotent)
INSERT INTO system_menu (name, permission, type, sort, status)
SELECT v.name, v.permission, 3, v.sort, 0
FROM (VALUES
    ('课程查询',       'course:query',          40),
    ('课程管理',       'course:manage',         41),
    ('成员管理',       'course:member:manage',  42),
    ('任务管理',       'course:task:manage',    43),
    ('作业提交',       'course:task:submit',    44),
    ('评价管理',       'course:eval:manage',    45),
    ('学习记录管理',   'course:record:manage',  46),
    ('学习计划管理',   'course:plan:manage',    47)
) AS v(name, permission, sort)
WHERE NOT EXISTS (
    SELECT 1 FROM system_menu m WHERE m.permission = v.permission AND m.deleted = FALSE
);

-- admin & teacher: course management permissions
INSERT INTO system_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM system_role r
JOIN system_menu m ON m.permission IN (
    'course:query', 'course:manage', 'course:member:manage',
    'course:task:manage', 'course:eval:manage'
) AND m.deleted = FALSE
WHERE r.code IN ('admin', 'teacher') AND r.deleted = FALSE
ON CONFLICT (role_id, menu_id) WHERE deleted = FALSE DO NOTHING;

-- student: query, submit, personal records & plans
INSERT INTO system_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM system_role r
JOIN system_menu m ON m.permission IN (
    'course:query', 'course:task:submit', 'course:record:manage', 'course:plan:manage'
) AND m.deleted = FALSE
WHERE r.code = 'student' AND r.deleted = FALSE
ON CONFLICT (role_id, menu_id) WHERE deleted = FALSE DO NOTHING;
