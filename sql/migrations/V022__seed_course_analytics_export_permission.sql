-- M2.4 V022: Seed only teacher course analytics export permission (Issue #81 P1).
-- Export endpoints still require both course:analytics:export and course:analytics:query.
-- No wildcard grants and no admin/student export permissions.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:analytics:export', '导出课程学情', '教师二次确认后导出授权课程的实时或归档学情四表工作簿')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code = 'course:analytics:export'
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;
