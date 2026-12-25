-- M2.1 V012: Seed explicit course invitation permissions (Issue #74).
-- Teacher receives management permissions; student receives preview/join permissions.
-- Admin receives NO course:* permissions; no wildcards.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:invitation:query',   '查询课程邀请码',     '查看本课程邀请码状态、掩码、有效期与版本'),
    ('course:invitation:open',    '开启课程邀请码',     '为进行中课程开启限时邀请码'),
    ('course:invitation:reset',   '重置课程邀请码',     '更换进行中课程邀请码并使旧码立即失效'),
    ('course:invitation:close',   '关闭课程邀请码',     '关闭本课程邀请码并清除可用校验值'),
    ('course:invitation:preview', '预览邀请码对应课程', '学生凭有效邀请码预览课程最少信息'),
    ('course:invitation:join',    '凭邀请码加入课程',   '学生复核后凭有效邀请码加入进行中课程')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:invitation:query',
    'course:invitation:open',
    'course:invitation:reset',
    'course:invitation:close'
)
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:invitation:preview',
    'course:invitation:join'
)
WHERE r.role_code = 'student'
ON CONFLICT (role_id, permission_id) DO NOTHING;
