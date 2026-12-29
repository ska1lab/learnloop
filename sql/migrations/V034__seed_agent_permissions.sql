-- M4 MVP-01 V034: Seed explicit teacher-only Agent task generation permission (Issue #114).
-- No wildcard grants; admin and student receive no Agent task generation permission.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:agent:task:generate', '教师生成任务草案', '教师在本课知识点与学生可见资料范围内生成待确认任务草案')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code = 'course:agent:task:generate'
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;
