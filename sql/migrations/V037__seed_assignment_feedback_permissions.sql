-- M4 MVP-02 V037: Seed explicit assignment submission, manual grading and
-- teacher feedback generation permissions (Issue #115).
-- No wildcard grants; admin receives none of these course permissions.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:task:submit', '提交作业', '学生在已分配作业型任务中提交一次文本作答'),
    ('course:task:grade', '批改作业', '教师查看单份作答并发布或修正人工评价'),
    ('course:agent:feedback:generate', '生成作业反馈草案', '教师针对单份作业作答生成待确认的文字反馈草案')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code = 'course:task:submit'
WHERE r.role_code = 'student'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN ('course:task:grade', 'course:agent:feedback:generate')
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;
