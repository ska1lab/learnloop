-- M2.4 V020: Seed only course analytics read permissions for teacher and student (Issue #80).
-- Snapshot tables, archive hook and export permission are intentionally deferred to T11 (#81).
-- No wildcard grants and no admin teaching permissions.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:analytics:query', '查看课程学情统计', '查看本人授课课程的实时学情概览、任务、学生与知识点统计'),
    ('course:analytics:me',    '查看本人学习概览', '查看本人在所选课程中的任务执行进度与知识点关联进度')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code = 'course:analytics:query'
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code = 'course:analytics:me'
WHERE r.role_code = 'student'
ON CONFLICT (role_id, permission_id) DO NOTHING;
