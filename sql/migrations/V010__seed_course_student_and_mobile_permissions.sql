-- M2.1 V010: Seed student course member management/import permissions (teacher) and mobile course permissions (student) (Issue #73).
-- Idempotent whether executed after #72 (V009) or standalone against V008: uses ON CONFLICT DO NOTHING.
-- Does NOT grant admin any course:* permissions; does NOT grant course:course:transfer or system:course-handover:*.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:course:list',   '课程列表查询',         '分页查询本人可见课程'),
    ('course:course:query',  '课程详情查询',         '查看本人所在课程的基本信息与状态'),
    ('course:member:list',   '课程成员列表查询',     '分页查询本课程教师团队或学生成员'),
    ('course:member:history','课程成员变更历史查询', '分页查询本课程成员加入、退出、移除与交接记录'),
    ('course:member:lookup', '精确匹配待添加成员',   '按完整工号或学号精确核对启用账号'),
    ('course:member:add',    '添加课程成员',         '向本课程添加协作教师或学生'),
    ('course:member:remove', '移除课程成员',         '移出本课程协作教师或学生'),
    ('course:member:leave',  '主动退出课程',         '协作教师退出团队或学生进行中主动退课'),
    ('course:member:import', '批量导入学生',         '通过 Excel 模板向本课程批量导入已有学生')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:member:list',
    'course:member:history',
    'course:member:lookup',
    'course:member:add',
    'course:member:remove',
    'course:member:import'
)
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:course:list',
    'course:course:query',
    'course:member:leave'
)
WHERE r.role_code = 'student'
ON CONFLICT (role_id, permission_id) DO NOTHING;
