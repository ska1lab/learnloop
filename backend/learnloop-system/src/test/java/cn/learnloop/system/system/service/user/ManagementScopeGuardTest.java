package cn.learnloop.system.system.service.user;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class ManagementScopeGuardTest {

    @Mock
    private AuditLogService auditLogService;

    private ManagementScopeGuard guard;

    @BeforeEach
    void setUp() {
        guard = new ManagementScopeGuard(auditLogService);
    }

    @Test
    void resolvesScopeForIndependentAdminDualRoleTeacherAndNonAdmins() {
        assertEquals(ManagementScope.ALL, guard.resolveScope(user(1L, "admin", Set.of("admin"))));
        assertEquals(ManagementScope.NON_ADMIN_USERS, guard.resolveScope(user(2L, "teacher", Set.of("teacher", "admin"))));
        assertEquals(ManagementScope.NONE, guard.resolveScope(user(3L, "teacher", Set.of("teacher"))));
        assertEquals(ManagementScope.NONE, guard.resolveScope(user(4L, "student", Set.of("student"))));
        assertEquals(ManagementScope.NONE, guard.resolveScope(user(4L, "student", Set.of("student", "admin"))));
        assertEquals(ManagementScope.NONE, guard.resolveScope(user(5L, "admin", Set.of())));
        assertEquals(ManagementScope.NONE, guard.resolveScope(null));
    }

    @Test
    void independentAdminCanManageAllTargetTypes() {
        LoginUser admin = user(1L, "admin", Set.of("admin"));
        assertTrue(guard.canManageTarget(admin, "student", List.of("student")));
        assertTrue(guard.canManageTarget(admin, "teacher", List.of("teacher")));
        assertTrue(guard.canManageTarget(admin, "teacher", List.of("admin", "teacher")));
        assertTrue(guard.canManageTarget(admin, "admin", List.of("admin")));
        verifyNoInteractions(auditLogService);
    }

    @Test
    void dualRoleTeacherOnlyManagesNonAdminStudentsAndTeachers() {
        LoginUser dualTeacher = user(2L, "teacher", Set.of("teacher", "admin"));
        assertTrue(guard.canManageTarget(dualTeacher, "student", List.of("student")));
        assertTrue(guard.canManageTarget(dualTeacher, "teacher", List.of("teacher")));
        assertFalse(guard.canManageTarget(dualTeacher, "teacher", List.of("admin", "teacher")));
        assertFalse(guard.canManageTarget(dualTeacher, "admin", List.of("admin")));
        assertFalse(guard.canManageTarget(dualTeacher, "unknown", List.of()));
    }

    @Test
    void assertCanManageTargetRejectsAndAuditsWhenDualRoleTeacherTargetsAdmin() {
        LoginUser dualTeacher = user(2L, "teacher", Set.of("teacher", "admin"));
        dualTeacher.setSessionId(88L);
        dualTeacher.setClientType("Web");
        HttpRequestMeta meta = new HttpRequestMeta("127.0.0.1", "JUnit-Agent", "JUnit");

        ServiceException ex = assertThrows(
                ServiceException.class,
                () -> guard.assertCanManageTarget(dualTeacher, 1L, "admin", List.of("admin"), meta, "/api/web/system/users/1")
        );
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> detailCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED),
                eq(2L),
                eq(1L),
                eq(88L),
                eq("Web"),
                eq("127.0.0.1"),
                eq(false),
                eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"),
                detailCaptor.capture()
        );
        assertEquals("/api/web/system/users/1", detailCaptor.getValue().get("path"));
        assertEquals("TARGET_OUT_OF_MANAGEMENT_SCOPE", detailCaptor.getValue().get("reason"));
    }

    @Test
    void assertCanManageTargetDeniesNormalTeacherFailClosed() {
        LoginUser teacher = user(3L, "teacher", Set.of("teacher"));
        ServiceException ex = assertThrows(
                ServiceException.class,
                () -> guard.assertCanManageTarget(teacher, 4L, "student", List.of("student"), null, "/api/web/system/users/4")
        );
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED),
                eq(3L), eq(4L), any(), any(), any(), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any()
        );
    }

    @Test
    void assertCanManageTargetRejectsAndAuditsNullActorFailClosed() {
        ServiceException ex = assertThrows(
                ServiceException.class,
                () -> guard.assertCanManageTarget(null, 4L, "student", List.of("student"), null, "/api/web/system/users/4")
        );
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED),
                eq(null), eq(4L), any(), any(), any(), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any()
        );
    }

    private static LoginUser user(Long id, String userType, Set<String> roles) {
        LoginUser user = new LoginUser();
        user.setUserId(id);
        user.setUserType(userType);
        user.setRoles(roles);
        return user;
    }
}
