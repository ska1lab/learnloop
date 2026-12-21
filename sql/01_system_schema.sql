-- LearnLoop Phase 3: System RBAC & Double-Token Authentication Schema (PostgreSQL)
-- No multi-tenancy columns by design.

CREATE TABLE IF NOT EXISTS system_dept (
    id          BIGSERIAL    PRIMARY KEY,
    name        VARCHAR(64)  NOT NULL,
    parent_id   BIGINT       NOT NULL DEFAULT 0,
    sort        INT          NOT NULL DEFAULT 0,
    status      SMALLINT     NOT NULL DEFAULT 0,
    creator     VARCHAR(64)  NOT NULL DEFAULT '',
    create_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater     VARCHAR(64)  NOT NULL DEFAULT '',
    update_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS system_class (
    id          BIGSERIAL    PRIMARY KEY,
    name        VARCHAR(64)  NOT NULL,
    dept_id     BIGINT       NOT NULL,
    grade       VARCHAR(16)  NOT NULL DEFAULT '',
    status      SMALLINT     NOT NULL DEFAULT 0,
    creator     VARCHAR(64)  NOT NULL DEFAULT '',
    create_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater     VARCHAR(64)  NOT NULL DEFAULT '',
    update_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE INDEX IF NOT EXISTS idx_system_class_dept_id ON system_class (dept_id);

CREATE TABLE IF NOT EXISTS system_users (
    id          BIGSERIAL    PRIMARY KEY,
    username    VARCHAR(64)  NOT NULL,
    password    VARCHAR(100) NOT NULL,
    nickname    VARCHAR(64)  NOT NULL,
    user_type   VARCHAR(16)  NOT NULL CHECK (user_type IN ('student', 'teacher', 'admin')),
    email       VARCHAR(128) NOT NULL DEFAULT '',
    dept_id     BIGINT,
    class_id    BIGINT,
    status      SMALLINT     NOT NULL DEFAULT 0,
    creator     VARCHAR(64)  NOT NULL DEFAULT '',
    create_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater     VARCHAR(64)  NOT NULL DEFAULT '',
    update_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_system_users_username
    ON system_users (username) WHERE deleted = FALSE;

CREATE TABLE IF NOT EXISTS system_role (
    id          BIGSERIAL    PRIMARY KEY,
    name        VARCHAR(64)  NOT NULL,
    code        VARCHAR(64)  NOT NULL,
    sort        INT          NOT NULL DEFAULT 0,
    status      SMALLINT     NOT NULL DEFAULT 0,
    remark      VARCHAR(255) NOT NULL DEFAULT '',
    creator     VARCHAR(64)  NOT NULL DEFAULT '',
    create_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater     VARCHAR(64)  NOT NULL DEFAULT '',
    update_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_system_role_code
    ON system_role (code) WHERE deleted = FALSE;

CREATE TABLE IF NOT EXISTS system_menu (
    id          BIGSERIAL    PRIMARY KEY,
    name        VARCHAR(64)  NOT NULL,
    permission  VARCHAR(100) NOT NULL DEFAULT '',
    type        SMALLINT     NOT NULL DEFAULT 2,
    parent_id   BIGINT       NOT NULL DEFAULT 0,
    path        VARCHAR(200) NOT NULL DEFAULT '',
    sort        INT          NOT NULL DEFAULT 0,
    status      SMALLINT     NOT NULL DEFAULT 0,
    creator     VARCHAR(64)  NOT NULL DEFAULT '',
    create_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater     VARCHAR(64)  NOT NULL DEFAULT '',
    update_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE TABLE IF NOT EXISTS system_user_role (
    id          BIGSERIAL    PRIMARY KEY,
    user_id     BIGINT       NOT NULL,
    role_id     BIGINT       NOT NULL,
    creator     VARCHAR(64)  NOT NULL DEFAULT '',
    create_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater     VARCHAR(64)  NOT NULL DEFAULT '',
    update_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_system_user_role
    ON system_user_role (user_id, role_id) WHERE deleted = FALSE;

CREATE TABLE IF NOT EXISTS system_role_menu (
    id          BIGSERIAL    PRIMARY KEY,
    role_id     BIGINT       NOT NULL,
    menu_id     BIGINT       NOT NULL,
    creator     VARCHAR(64)  NOT NULL DEFAULT '',
    create_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater     VARCHAR(64)  NOT NULL DEFAULT '',
    update_time TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted     BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_system_role_menu
    ON system_role_menu (role_id, menu_id) WHERE deleted = FALSE;

CREATE TABLE IF NOT EXISTS system_oauth2_refresh_token (
    id            BIGSERIAL    PRIMARY KEY,
    refresh_token VARCHAR(128) NOT NULL,
    user_id       BIGINT       NOT NULL,
    user_type     VARCHAR(16)  NOT NULL,
    expires_time  TIMESTAMP  NOT NULL,
    creator       VARCHAR(64)  NOT NULL DEFAULT '',
    create_time   TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater       VARCHAR(64)  NOT NULL DEFAULT '',
    update_time   TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted       BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_oauth2_refresh_token
    ON system_oauth2_refresh_token (refresh_token);
CREATE INDEX IF NOT EXISTS idx_oauth2_refresh_token_user
    ON system_oauth2_refresh_token (user_id);

CREATE TABLE IF NOT EXISTS system_oauth2_access_token (
    id            BIGSERIAL    PRIMARY KEY,
    access_token  VARCHAR(128) NOT NULL,
    refresh_token VARCHAR(128) NOT NULL,
    user_id       BIGINT       NOT NULL,
    user_type     VARCHAR(16)  NOT NULL,
    expires_time  TIMESTAMP  NOT NULL,
    creator       VARCHAR(64)  NOT NULL DEFAULT '',
    create_time   TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updater       VARCHAR(64)  NOT NULL DEFAULT '',
    update_time   TIMESTAMP  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    deleted       BOOLEAN      NOT NULL DEFAULT FALSE
);

CREATE UNIQUE INDEX IF NOT EXISTS uk_oauth2_access_token
    ON system_oauth2_access_token (access_token);
CREATE INDEX IF NOT EXISTS idx_oauth2_access_token_user
    ON system_oauth2_access_token (user_id);
CREATE INDEX IF NOT EXISTS idx_oauth2_access_token_refresh
    ON system_oauth2_access_token (refresh_token);

-- Seed baseline roles (idempotent)
INSERT INTO system_role (name, code, sort, status, remark) VALUES
    ('管理员', 'admin',   1, 0, '系统管理员'),
    ('教师',   'teacher', 2, 0, '课程教师'),
    ('学生',   'student', 3, 0, '课程学生')
ON CONFLICT (code) WHERE deleted = FALSE DO NOTHING;

-- Seed baseline system permissions (idempotent)
INSERT INTO system_menu (name, permission, type, sort, status)
SELECT v.name, v.permission, 3, v.sort, 0
FROM (VALUES
    ('用户查询',     'system:user:query',    1),
    ('用户管理',     'system:user:manage',   2),
    ('强制下线',     'system:auth:kickout',  3),
    ('院系查询',     'system:dept:query',    4),
    ('院系管理',     'system:dept:manage',   5),
    ('班级查询',     'system:class:query',   6),
    ('班级管理',     'system:class:manage',  7),
    ('角色查询',     'system:role:query',    8),
    ('角色管理',     'system:role:manage',   9)
) AS v(name, permission, sort)
WHERE NOT EXISTS (
    SELECT 1 FROM system_menu m WHERE m.permission = v.permission AND m.deleted = FALSE
);

-- Bind all baseline system permissions to admin role (idempotent)
INSERT INTO system_role_menu (role_id, menu_id)
SELECT r.id, m.id
FROM system_role r
JOIN system_menu m ON m.permission LIKE 'system:%' AND m.deleted = FALSE
WHERE r.code = 'admin' AND r.deleted = FALSE
ON CONFLICT (role_id, menu_id) WHERE deleted = FALSE DO NOTHING;
