-- M1 V003: Seed preset system roles and explicit M1 permissions (no wildcard grants, no user credentials).

INSERT INTO sys_role (role_code, role_name, description) VALUES
    ('student', '学生', '学生基础角色'),
    ('teacher', '教师', '教师基础角色'),
    ('admin',   '管理员', '平台管理角色（仅显式系统管理权限，无教学与通配权限）')
ON CONFLICT (role_code) DO NOTHING;

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('system:user:list',           '用户列表查询',     '分页查询及筛选管理范围内的用户账号'),
    ('system:user:query',          '用户详情查询',     '查看管理范围内的用户详情'),
    ('system:user:create',         '创建用户',         '手动创建师生或独立管理员账号'),
    ('system:user:update',         '编辑用户',         '维护用户资料与登录名及头像'),
    ('system:user:change-status',  '启停用户',         '启用或禁用管理范围内的用户账号'),
    ('system:user:reset-password', '重置密码',         '重置用户密码并撤销全部旧会话'),
    ('system:user:assign-role',    '分配角色',         '授予或撤销教师的管理员角色并查询可分配角色'),
    ('system:user:import',         '批量导入用户',     '下载模板并批量导入普通师生账号'),
    ('system:session:list',        '在线会话查询',     '查询管理范围内的有效登录会话'),
    ('system:session:revoke',      '强制下线会话',     '撤销管理范围内的指定或用户全部会话'),
    ('system:audit:list',          '安全审计列表查询', '分页查询可见范围内的安全审计事件'),
    ('system:audit:query',         '安全审计详情查询', '查看可见范围内的安全审计事件详情')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'system:user:list',
    'system:user:query',
    'system:user:create',
    'system:user:update',
    'system:user:change-status',
    'system:user:reset-password',
    'system:user:assign-role',
    'system:user:import',
    'system:session:list',
    'system:session:revoke',
    'system:audit:list',
    'system:audit:query'
)
WHERE r.role_code = 'admin'
ON CONFLICT (role_id, permission_id) DO NOTHING;
