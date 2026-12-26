-- M2.3 V017: Seed explicit Web course task management permissions for teacher role (Issue #77).
-- No wildcard grants, no admin teaching permissions.
-- Student task permissions (T08 #78) and withdraw/progress permissions (T09 #79) are seeded with their endpoints.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:task:list',    '课程教学任务列表', '查询本课程教学任务列表与筛选结果'),
    ('course:task:create',  '新建教学任务草稿', '在筹备或进行中课程内新建教学任务草稿'),
    ('course:task:query',   '查看教学任务详情', '查看本课程教学任务详情、变更记录与发布预览'),
    ('course:task:update',  '编辑教学任务草稿', '编辑本课程教学任务草稿及关联知识点'),
    ('course:task:publish', '确认发布教学任务', '复核关联知识点并确认发布进行中课程任务'),
    ('course:task:delete',  '删除教学任务草稿', '仅仍有授课资格的创建者或课程负责人可删除草稿')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:task:list',
    'course:task:create',
    'course:task:query',
    'course:task:update',
    'course:task:publish',
    'course:task:delete'
)
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;
