package cn.learnloop.framework.security.core.service;

import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.framework.security.core.SecurityFrameworkUtils;
import org.springframework.util.StringUtils;

import java.util.Arrays;
import java.util.Set;

/**
 * RBAC 权限校验服务（Bean 名称：ss），配合 {@code @PreAuthorize("@ss.hasPermission('...')")} 使用。
 * 遵循 fail-closed 原则：无登录用户、权限集为空或参数非法时一律返回 {@code false}。
 */
public class SecurityFrameworkService {

    public boolean hasPermission(String permission) {
        if (!StringUtils.hasText(permission)) {
            return false;
        }
        return hasAnyPermissions(permission);
    }

    public boolean hasAnyPermissions(String... permissions) {
        if (permissions == null || permissions.length == 0) {
            return false;
        }
        LoginUser loginUser = SecurityFrameworkUtils.getLoginUser().orElse(null);
        if (loginUser == null || loginUser.getPermissions() == null || loginUser.getPermissions().isEmpty()) {
            return false;
        }
        Set<String> granted = loginUser.getPermissions();
        return Arrays.stream(permissions)
                .filter(StringUtils::hasText)
                .anyMatch(granted::contains);
    }

    public boolean hasRole(String role) {
        if (!StringUtils.hasText(role)) {
            return false;
        }
        return hasAnyRoles(role);
    }

    public boolean hasAnyRoles(String... roles) {
        if (roles == null || roles.length == 0) {
            return false;
        }
        LoginUser loginUser = SecurityFrameworkUtils.getLoginUser().orElse(null);
        if (loginUser == null || loginUser.getRoles() == null || loginUser.getRoles().isEmpty()) {
            return false;
        }
        Set<String> granted = loginUser.getRoles();
        return Arrays.stream(roles)
                .filter(StringUtils::hasText)
                .anyMatch(granted::contains);
    }
}
