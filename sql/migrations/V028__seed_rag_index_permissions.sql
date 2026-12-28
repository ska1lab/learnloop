-- M3-E06 V028: Seed explicit course RAG index permissions for teacher role only (Issue #100).
-- No wildcard grants; student and admin roles receive no index maintenance permissions.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:rag:list',    '查看课程索引进度',   '查看本课索引状态、重建目标、任务阶段与脱敏结构化预览'),
    ('course:rag:rebuild', '重建课程索引',       '按课程或单份资料人工触发索引重建与向量空间切换后的重建'),
    ('course:rag:retry',   '重试索引任务',       '为最终失败的索引任务沿用原资料版本新建重试任务'),
    ('course:rag:cancel',  '取消索引任务',       '取消候选版本等待或执行中的索引任务并协作停止'),
    ('course:rag:exclude', '排除重建目标',       '教师确认排除确实无法重建的资料版本以恢复课程问答')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:rag:list',
    'course:rag:rebuild',
    'course:rag:retry',
    'course:rag:cancel',
    'course:rag:exclude'
)
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;
