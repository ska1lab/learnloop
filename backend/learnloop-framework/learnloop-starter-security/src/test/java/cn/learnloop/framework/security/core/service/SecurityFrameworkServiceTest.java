package cn.learnloop.framework.security.core.service;

import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.framework.security.core.SecurityFrameworkUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class SecurityFrameworkServiceTest {

    private final SecurityFrameworkService service = new SecurityFrameworkService();

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void deniesByDefaultWhenUnauthenticated() {
        assertFalse(service.hasPermission("course:read"));
        assertFalse(service.hasRole("teacher"));
    }

    @Test
    void grantsOnlyMatchingPermissionAndRole() {
        LoginUser user = new LoginUser();
        user.setUserId(1L);
        user.setUserType("teacher");
        user.setRoles(Set.of("teacher"));
        user.setPermissions(Set.of("course:read", "course:write"));
        SecurityFrameworkUtils.setLoginUser(user);

        assertTrue(service.hasPermission("course:read"));
        assertTrue(service.hasAnyPermissions("admin:all", "course:write"));
        assertFalse(service.hasPermission("system:user:delete"));
        assertTrue(service.hasRole("teacher"));
        assertFalse(service.hasRole("admin"));
    }
}
