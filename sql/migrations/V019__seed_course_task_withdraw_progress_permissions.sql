-- M2.3 V019: Seed explicit teacher course task withdrawal and progress query permissions (Issue #79).
-- No wildcard grants, no admin teaching permissions, no student grants.
-- Copy-as-new-draft reuses course:task:create; restricted published edit reuses course:task:update.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:task:withdraw', '撤回教学任务', '撤回本课程已发布教学任务并记录原因与完整历史'),
    ('course:task:progress', '查看任务进度', '只读查看本课程任务的分配范围与学生学习进度汇总')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:task:withdraw',
    'course:task:progress'
)
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;
