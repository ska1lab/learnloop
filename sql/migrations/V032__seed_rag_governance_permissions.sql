-- M3-E09 V032: Seed explicit QA feedback, course QA quality reporting,
-- and independent-admin AI monitoring/rebuild permissions (Issue #103).
-- No wildcard grants; admin receives no course content permissions.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:qa:feedback',          '提交问答反馈',       '对本人合格且未受保护的问答轮次提交、修改或撤回反馈'),
    ('course:qa:quality',           '查看课程问答质量',   '查看本课程匿名聚合的学生问答质量汇总'),
    ('system:ai-monitoring:query',  '查看 AI 运行概览',   '独立管理员查看模型调用、索引队列、配置变更与脱敏异常'),
    ('system:ai-monitoring:rebuild','维护性重建课程索引', '独立管理员按课程触发维护性索引重建')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN ('course:qa:feedback', 'course:qa:quality')
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN ('course:qa:feedback')
WHERE r.role_code = 'student'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN ('system:ai-monitoring:query', 'system:ai-monitoring:rebuild')
WHERE r.role_code = 'admin'
ON CONFLICT (role_id, permission_id) DO NOTHING;
