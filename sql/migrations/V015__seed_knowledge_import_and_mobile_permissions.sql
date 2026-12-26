-- M2.2 V015: Seed Excel knowledge import permission for teacher and read permissions for student (Issue #76).
-- No wildcard grants, no admin teaching permissions.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:knowledge:import', '导入知识点目录', '通过标准 XLSX 模板预览并批量导入本课程章节与知识点')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code = 'course:knowledge:import'
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:knowledge:list',
    'course:knowledge:query'
)
WHERE r.role_code = 'student'
ON CONFLICT (role_id, permission_id) DO NOTHING;
