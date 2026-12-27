-- M3-E03 V026: Seed explicit course material permissions for teacher and student (Issue #97).
-- No wildcard grants, no admin teaching permissions.
-- Student and teacher share list/query/download codes; the service layer filters by role and visibility.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('course:material:list',     '课程资料列表查询', '查询本课程资料列表、搜索与配额视图'),
    ('course:material:query',    '课程资料详情查询', '查看本课程资料详情、版本与关联知识点'),
    ('course:material:upload',   '上传课程资料',     '上传单文件课程资料并登记首版与索引任务'),
    ('course:material:update',   '编辑课程资料',     '编辑本课程资料元数据、可见性与知识点关联并确认隐藏内容'),
    ('course:material:replace',  '替换课程资料版本', '为课程资料上传候选替换版本并登记索引任务'),
    ('course:material:delete',   '删除课程资料',     '将课程资料移入回收站并立即收权'),
    ('course:material:restore',  '恢复课程资料',     '在 30 天内从回收站恢复课程资料为仅教师可见'),
    ('course:material:download', '下载课程资料原件', '按当前授权下载可见版本原件（支持 Range）')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:material:list',
    'course:material:query',
    'course:material:upload',
    'course:material:update',
    'course:material:replace',
    'course:material:delete',
    'course:material:restore',
    'course:material:download'
)
WHERE r.role_code = 'teacher'
ON CONFLICT (role_id, permission_id) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'course:material:list',
    'course:material:query',
    'course:material:download'
)
WHERE r.role_code = 'student'
ON CONFLICT (role_id, permission_id) DO NOTHING;
