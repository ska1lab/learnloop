-- M2.1 V008: Seed explicit course lifecycle permissions for teacher role only (Issue #71).
-- No wildcard grants, no admin teaching permissions, no user credentials.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:course:list',     '课程列表查询',   '分页查询本人授课课程'),
    ('course:course:overview', '教师工作台概览', '查看本人教师工作台汇总'),
    ('course:course:create',   '创建课程',       '自主创建筹备中的课程并成为负责人'),
    ('course:course:query',    '课程详情查询',   '查看本人所在课程的基本信息与状态'),
    ('course:course:update',   '编辑课程',       '负责人编辑本课程基本信息'),
    ('course:course:open',     '开启课程',       '负责人手动开启筹备课程'),
    ('course:course:archive',  '归档课程',       '负责人手动归档进行中课程'),
    ('course:course:restore',  '恢复课程',       '负责人将已归档课程恢复为进行中'),
    ('course:course:delete',   '删除空白筹备课', '负责人逻辑删除无其他成员和业务数据的筹备课程')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:course:list',
    'course:course:overview',
    'course:course:create',
    'course:course:query',
    'course:course:update',
    'course:course:open',
    'course:course:archive',
    'course:course:restore',
    'course:course:delete'
)
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;
