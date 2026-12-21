package cn.learnloop.module.system.service.permission;

import java.util.Set;

/**
 * RBAC 角色与权限查询服务。
 */
public interface PermissionService {

    Set<String> getUserRoleCodes(Long userId);

    Set<String> getUserPermissions(Long userId);

    void assignUserRoles(Long userId, Set<Long> roleIds);
}
