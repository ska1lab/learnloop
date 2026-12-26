-- M2.3 V018: Seed explicit Mobile course task execution permissions for student role (Issue #78).
-- No wildcard grants, no admin grants, no teacher task execution grants.
-- Teacher task management permissions remain in V017; withdraw/progress query permissions come with T09 #79.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:task:list',     '查看本人课程任务列表', '查询本人已分配且已发布的课程任务列表与筛选结果'),
    ('course:task:query',    '查看本人任务详情', '查看本人已分配且已发布的课程任务详情与关联知识点'),
    ('course:task:todo',     '查看待办任务', '汇总本人进行中课程的待完成必做与选做任务'),
    ('course:task:view',     '上报任务查看', '进入本人任务详情时更新首次与最近查看时间'),
    ('course:task:complete', '标记任务完成与撤销', '标记或撤销本人任务完成状态并记录进度事件'),
    ('course:task:history',  '查看本人进度历史', '查看本人任务完成与撤销进度事件记录')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:task:list',
    'course:task:query',
    'course:task:todo',
    'course:task:view',
    'course:task:complete',
    'course:task:history'
)
WHERE r.role_code = 'student'
ON CONFLICT (role_id, permission_id) DO NOTHING;
