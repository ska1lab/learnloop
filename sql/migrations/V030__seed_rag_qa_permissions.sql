-- M3-E07 V030: Seed explicit course QA permissions for teacher and student,
-- plus teacher-only retrieval diagnostic permission (Issue #101).
-- No wildcard grants; admin role receives no course content permissions.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:qa:ask',    '提交课程问答', '在本人会话中发起首问或追加提问'),
    ('course:qa:list',   '查看本人问答会话', '查询本人在本课程的问答会话列表'),
    ('course:qa:query',  '查看本人问答轮次', '查看本人轮次状态、结果、引用与原文展开'),
    ('course:qa:update', '重命名问答会话', '修改本人问答会话标题'),
    ('course:qa:delete', '删除问答会话', '删除本人问答会话并取消在途轮次'),
    ('course:qa:cancel', '停止问答轮次', '主动停止本人在途问答轮次'),
    ('course:rag:test',  '教师检索诊断', '在本人有权访问的课程中执行纯检索诊断试问')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:qa:ask', 'course:qa:list', 'course:qa:query',
    'course:qa:update', 'course:qa:delete', 'course:qa:cancel',
    'course:rag:test'
)
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:qa:ask', 'course:qa:list', 'course:qa:query',
    'course:qa:update', 'course:qa:delete', 'course:qa:cancel'
)
WHERE r.role_code = 'student'
ON CONFLICT (role_id, permission_id) DO NOTHING;
