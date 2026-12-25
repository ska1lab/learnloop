-- M2.2 V014: Seed explicit Web knowledge point management permissions for teacher role (Issue #75).
-- No wildcard grants, no admin teaching permissions.
-- Excel import (course:knowledge:import) and student read permissions (course:knowledge:list/query)
-- are deferred to Issue #76 (T06) when those endpoints land.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:knowledge:list',         '课程知识点目录查询', '查询本课程章节与知识点有序目录树及搜索结果'),
    ('course:knowledge:query',        '知识点详情查询',     '查看本课程章节或知识点详情及前置关系'),
    ('course:knowledge:create',       '新建章节与知识点',   '在筹备或进行中课程内新建章节或知识点'),
    ('course:knowledge:update',       '编辑章节与知识点',   '编辑本课程章节或知识点教学属性'),
    ('course:knowledge:move',         '移动与排序知识点',   '调整本课程目录树节点位置与同级顺序'),
    ('course:knowledge:prerequisite', '维护前置知识点',     '设置或清空本课程知识点的前置关系'),
    ('course:knowledge:status',       '停用与恢复知识点',   '停用或恢复本课程知识点状态并保留历史关联'),
    ('course:knowledge:delete',       '删除章节与知识点',   '逻辑删除无引用的知识点或空章节')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:knowledge:list',
    'course:knowledge:query',
    'course:knowledge:create',
    'course:knowledge:update',
    'course:knowledge:move',
    'course:knowledge:prerequisite',
    'course:knowledge:status',
    'course:knowledge:delete'
)
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;
