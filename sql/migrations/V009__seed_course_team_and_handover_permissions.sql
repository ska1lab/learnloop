-- M2.1 V009: Seed course teacher team, member management, and independent admin handover permissions (Issue #72).
-- No wildcard grants, no teaching permissions granted to admin, student permissions reserved for #73 (V010).

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:member:list',             '课程成员列表查询',       '分页查询本课程教师团队或学生成员'),
    ('course:member:history',          '课程成员变更历史查询',   '分页查询本课程成员加入、退出、移除与交接记录'),
    ('course:member:lookup',           '精确匹配待添加成员',     '按完整工号或学号精确核对启用账号'),
    ('course:member:add',              '添加课程成员',           '向本课程添加协作教师或学生'),
    ('course:member:remove',           '移除课程成员',           '移出本课程协作教师或学生'),
    ('course:member:leave',            '主动退出课程',           '协作教师或学生本人退出当前课程'),
    ('course:course:transfer',         '转让课程负责人',         '筹备或进行中课程负责人正常转让给启用协作教师'),
    ('system:course-handover:list',    '待异常交接课程查询',     '独立管理员分页查询负责人已禁用的待交接课程最少信息'),
    ('system:course-handover:transfer','执行课程负责人异常交接', '独立管理员将负责人已禁用课程交接给启用教师')
ON CONFLICT (permission_code) DO NOTHING;

-- Teacher role receives member management and normal transfer permissions only.
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:member:list',
    'course:member:history',
    'course:member:lookup',
    'course:member:add',
    'course:member:remove',
    'course:member:leave',
    'course:course:transfer'
)
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;

-- Independent admin role receives handover permissions only; NO course:* teaching permissions.
INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'system:course-handover:list',
    'system:course-handover:transfer'
)
WHERE r.role_code = 'admin'
ON CONFLICT (role_id, permission_id) DO NOTHING;
