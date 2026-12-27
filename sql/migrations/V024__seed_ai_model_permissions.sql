-- M3-E02 V024: Seed explicit AI model management permissions for the independent admin role only.
-- No wildcard grants; teacher/student roles and course permissions are intentionally untouched.

INSERT INTO sys_permission (permission_code, permission_name, description) VALUES
    ('system:ai-model:list',              '模型配置列表查询', '查看平台模型配置、生效版本、草稿版本与全局停用状态'),
    ('system:ai-model:query',             '模型配置详情查询', '查看模型配置详情与版本历史（仅掩码凭据）'),
    ('system:ai-model:create',            '创建模型配置',     '新增对话或向量化模型配置及首个草稿版本'),
    ('system:ai-model:update',            '编辑模型配置',     '修改模型配置元信息或创建新的调用参数草稿版本'),
    ('system:ai-model:delete',            '删除模型配置',     '软删除未生效的模型配置'),
    ('system:ai-model:test',              '测试模型连通性',   '对草稿版本发起受控非教学连通性测试'),
    ('system:ai-model:activate',          '启用模型版本',     '确认后启用通过测试的草稿版本'),
    ('system:ai-model:disable',           '紧急停用单个模型', '清除指定模型配置的生效指针并取消在途调用'),
    ('system:ai-model:emergency-disable', '全局紧急停用模型', '立即停用全部模型能力并取消在途调用'),
    ('system:ai-model:emergency-restore', '恢复全局模型能力', '确认后恢复被全局紧急停用的模型能力')
ON CONFLICT (permission_code) DO NOTHING;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT r.id, p.id
FROM sys_role r
JOIN sys_permission p ON p.permission_code IN (
    'system:ai-model:list',
    'system:ai-model:query',
    'system:ai-model:create',
    'system:ai-model:update',
    'system:ai-model:delete',
    'system:ai-model:test',
    'system:ai-model:activate',
    'system:ai-model:disable',
    'system:ai-model:emergency-disable',
    'system:ai-model:emergency-restore'
)
WHERE r.role_code = 'admin'
ON CONFLICT (role_id, permission_id) DO NOTHING;
