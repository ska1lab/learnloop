package cn.learnloop.system.system.service.user;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.SystemErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.UpdateUserRolesBO;
import cn.learnloop.system.system.domain.entity.SysRole;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.vo.RoleVO;
import cn.learnloop.system.system.domain.vo.UserQueryRow;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysStudentProfileMapper;
import cn.learnloop.system.system.mapper.SysTeacherProfileMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.mapper.SysUserRoleMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.TemporaryPasswordGenerator;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SystemUserRoleServiceTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Mock
    private SysUserMapper sysUserMapper;
    @Mock
    private SysRoleMapper sysRoleMapper;
    @Mock
    private SysStudentProfileMapper sysStudentProfileMapper;
    @Mock
    private SysTeacherProfileMapper sysTeacherProfileMapper;
    @Mock
    private SysUserRoleMapper sysUserRoleMapper;
    @Mock
    private PasswordEncoder passwordEncoder;
    @Mock
    private TemporaryPasswordGenerator temporaryPasswordGenerator;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private UserSessionRevocationService userSessionRevocationService;

    private SystemUserServiceImpl service;

    @BeforeEach
    void setUp() {
        ManagementScopeGuard guard = new ManagementScopeGuard(auditLogService);
        UserProfileAssembler assembler = new UserProfileAssembler();
        PlatformTransactionManager txManager = new PlatformTransactionManager() {
            @Override
            public TransactionStatus getTransaction(TransactionDefinition definition) {
                return new SimpleTransactionStatus();
            }

            @Override
            public void commit(TransactionStatus status) {
            }

            @Override
            public void rollback(TransactionStatus status) {
            }
        };
        service = new SystemUserServiceImpl(
                sysUserMapper,
                sysRoleMapper,
                sysStudentProfileMapper,
                sysTeacherProfileMapper,
                sysUserRoleMapper,
                passwordEncoder,
                temporaryPasswordGenerator,
                auditLogService,
                guard,
                assembler,
                userSessionRevocationService,
                txManager,
                new UserCreationSupport(sysUserMapper, sysStudentProfileMapper, sysTeacherProfileMapper,
                        sysUserRoleMapper, passwordEncoder, temporaryPasswordGenerator),
                java.time.Clock.systemUTC(),
                java.util.List.of()
        );
    }

    @Test
    void listAssignableRolesRequiresIndependentAdminAndMapsRoleVO() {
        ServiceException denied = assertThrows(ServiceException.class, () ->
                service.listAssignableRoles(dualRoleTeacher(2L), meta(), "/api/web/system/roles"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), denied.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED),
                eq(2L), eq(null), eq(20L), eq("Web"), eq("127.0.0.1"),
                eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any());

        SysRole student = role(1L, "student", "学生", "学生基础角色");
        SysRole teacher = role(2L, "teacher", "教师", "教师基础角色");
        SysRole admin = role(3L, "admin", "管理员", "平台管理角色");
        when(sysRoleMapper.selectAllActiveRoles()).thenReturn(List.of(student, teacher, admin));

        List<RoleVO> result = service.listAssignableRoles(independentAdmin(1L), meta(), "/api/web/system/roles");
        assertEquals(3, result.size());
        assertEquals("1", result.get(0).getId());
        assertEquals("student", result.get(0).getRoleCode());
        assertEquals("admin", result.get(2).getRoleCode());
    }

    @Test
    void rejectsDualRoleTeacherStudentAndSelfModification() {
        ServiceException dualDenied = assertThrows(ServiceException.class, () ->
                service.updateUserRoles(dualRoleTeacher(2L), 5L, bo("{\"roles\":[\"teacher\",\"admin\"]}"),
                        meta(), "/api/web/system/users/5/roles"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), dualDenied.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED),
                eq(2L), eq(5L), eq(20L), eq("Web"), eq("127.0.0.1"),
                eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any());
        verify(sysUserRoleMapper, never()).insertIgnore(any(), any());
        verify(sysUserRoleMapper, never()).deleteRelation(any(), any());

        ServiceException selfDenied = assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 1L, bo("{\"roles\":[\"admin\"]}"),
                        meta(), "/api/web/system/users/1/roles"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), selfDenied.getCode());
    }

    @Test
    void rejectsUnknownFieldsEmptyDuplicatesInvalidRoleCodesAndMissingTarget() {
        assertTrue(bo("{\"roles\":[\"teacher\",\"admin\"],\"userType\":\"admin\"}").hasUnknownFields());
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 5L,
                        bo("{\"roles\":[\"teacher\",\"admin\"],\"userType\":\"admin\"}"),
                        meta(), "/api/web/system/users/5/roles")).getCode());

        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 5L, bo("{}"),
                        meta(), "/api/web/system/users/5/roles")).getCode());

        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 5L, bo("{\"roles\":[]}"),
                        meta(), "/api/web/system/users/5/roles")).getCode());

        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 5L, bo("{\"roles\":[\"teacher\",\"teacher\"]}"),
                        meta(), "/api/web/system/users/5/roles")).getCode());

        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 5L, bo("{\"roles\":[\"super_admin\"]}"),
                        meta(), "/api/web/system/users/5/roles")).getCode());

        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 5L, bo("{\"roles\":[\" teacher \"]}"),
                        meta(), "/api/web/system/users/5/roles")).getCode());

        when(sysUserMapper.selectUserDetailRowById(999L)).thenReturn(null);
        assertEquals(SystemErrorCodeConstants.USER_NOT_FOUND.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 999L, bo("{\"roles\":[\"teacher\",\"admin\"]}"),
                        meta(), "/api/web/system/users/999/roles")).getCode());
    }

    @Test
    void rejectsIllegalIdentityRoleCombinations() {
        when(sysUserMapper.selectUserDetailRowById(10L)).thenReturn(row(10L, "student"));
        when(sysUserMapper.selectUserDetailRowById(11L)).thenReturn(row(11L, "teacher"));
        when(sysUserMapper.selectUserDetailRowById(12L)).thenReturn(row(12L, "admin"));

        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 10L, bo("{\"roles\":[\"student\",\"admin\"]}"),
                        meta(), "/api/web/system/users/10/roles")).getCode());
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 11L, bo("{\"roles\":[\"admin\"]}"),
                        meta(), "/api/web/system/users/11/roles")).getCode());
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 11L, bo("{\"roles\":[\"teacher\",\"student\"]}"),
                        meta(), "/api/web/system/users/11/roles")).getCode());
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 12L, bo("{\"roles\":[\"teacher\"]}"),
                        meta(), "/api/web/system/users/12/roles")).getCode());
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), assertThrows(ServiceException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 12L, bo("{\"roles\":[\"admin\",\"teacher\"]}"),
                        meta(), "/api/web/system/users/12/roles")).getCode());
    }

    @Test
    void skipsWriteWhenRoleSetUnchanged() {
        when(sysUserMapper.selectUserDetailRowById(5L)).thenReturn(row(5L, "teacher"));
        when(sysRoleMapper.selectByRoleCode("admin")).thenReturn(role(3L, "admin", "管理员", ""));
        when(sysUserMapper.selectByIdForUpdate(5L)).thenReturn(user(5L, "teacher"));
        when(sysRoleMapper.selectRoleCodesByUserIdFresh(5L)).thenReturn(List.of("admin", "teacher"));

        service.updateUserRoles(independentAdmin(1L), 5L, bo("{\"roles\":[\"teacher\",\"admin\"]}"),
                meta(), "/api/web/system/users/5/roles");

        verify(sysUserRoleMapper, never()).insertIgnore(any(), any());
        verify(sysUserRoleMapper, never()).deleteRelation(any(), any());
        verify(userSessionRevocationService, never()).revokeAllUserSessionsInCurrentTx(any(), any(), any(), any());
    }

    @Test
    void grantsAdminRoleWritesDirectAuditAndPropagatesFailureForRollback() {
        when(sysUserMapper.selectUserDetailRowById(5L)).thenReturn(row(5L, "teacher"));
        when(sysRoleMapper.selectByRoleCode("admin")).thenReturn(role(3L, "admin", "管理员", ""));
        when(sysUserMapper.selectByIdForUpdate(5L)).thenReturn(user(5L, "teacher"));
        when(sysRoleMapper.selectRoleCodesByUserIdFresh(5L)).thenReturn(List.of("teacher"));
        when(sysUserMapper.touchUpdatedByAdmin(eq(5L), eq("1"), any())).thenReturn(1);
        when(userSessionRevocationService.revokeAllUserSessionsInCurrentTx(
                eq(5L), eq(1L), eq("ROLE_CHANGED"), eq("127.0.0.1"))).thenReturn(2);
        doThrow(new DataAccessResourceFailureException("audit down"))
                .when(auditLogService).recordInCurrentTx(
                        eq(AuditEventType.ROLE_GRANTED), eq(1L), eq(5L), eq(10L),
                        eq("Web"), eq("127.0.0.1"), eq(true), eq("ADMIN_ROLE_GRANTED"), any());

        assertThrows(DataAccessResourceFailureException.class, () ->
                service.updateUserRoles(independentAdmin(1L), 5L, bo("{\"roles\":[\"teacher\",\"admin\"]}"),
                        meta(), "/api/web/system/users/5/roles"));

        verify(sysUserRoleMapper).insertIgnore(5L, 3L);
        verify(sysUserMapper).touchUpdatedByAdmin(eq(5L), eq("1"), any());
        verify(auditLogService, never()).enqueueOutboxInCurrentTx(
                eq(AuditEventType.ROLE_GRANTED), any(), any(), any(), any(), any(), eq(true), any(), any());
    }

    @Test
    void revokesAdminRoleRevokesSessionsAndEnqueuesOutboxWithCoalescedFlush() {
        when(sysUserMapper.selectUserDetailRowById(5L)).thenReturn(row(5L, "teacher"));
        when(sysRoleMapper.selectByRoleCode("admin")).thenReturn(role(3L, "admin", "管理员", ""));
        when(sysUserMapper.selectByIdForUpdate(5L)).thenReturn(user(5L, "teacher"));
        when(sysRoleMapper.selectRoleCodesByUserIdFresh(5L)).thenReturn(List.of("admin", "teacher"));
        when(sysUserMapper.touchUpdatedByAdmin(eq(5L), eq("1"), any())).thenReturn(1);
        when(userSessionRevocationService.revokeAllUserSessionsInCurrentTx(
                eq(5L), eq(1L), eq("ROLE_CHANGED"), eq("127.0.0.1"))).thenReturn(1);

        service.updateUserRoles(independentAdmin(1L), 5L, bo("{\"roles\":[\"teacher\"]}"),
                meta(), "/api/web/system/users/5/roles");

        verify(sysUserRoleMapper).deleteRelation(5L, 3L);
        verify(sysUserMapper).touchUpdatedByAdmin(eq(5L), eq("1"), any());
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> detailCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).enqueueOutboxInCurrentTx(
                eq(AuditEventType.ROLE_REVOKED),
                eq(1L), eq(5L), eq(10L), eq("Web"), eq("127.0.0.1"),
                eq(true), eq("ADMIN_ROLE_REVOKED"), detailCaptor.capture());
        assertEquals("admin", detailCaptor.getValue().get("roleCode"));
        assertEquals("teacher", detailCaptor.getValue().get("roles"));
        assertEquals(1, detailCaptor.getValue().get("count"));
        verify(auditLogService).scheduleOutboxFlushAfterCommit(anyInt());
    }

    private UpdateUserRolesBO bo(String json) {
        return objectMapper.readValue(json, UpdateUserRolesBO.class);
    }

    private static LoginUser independentAdmin(Long userId) {
        LoginUser u = new LoginUser();
        u.setUserId(userId);
        u.setSessionId(10L);
        u.setClientType("Web");
        u.setUserType("admin");
        u.setRoles(Set.of("admin"));
        u.setPermissions(Set.of("system:user:assign-role"));
        return u;
    }

    private static LoginUser dualRoleTeacher(Long userId) {
        LoginUser u = new LoginUser();
        u.setUserId(userId);
        u.setSessionId(20L);
        u.setClientType("Web");
        u.setUserType("teacher");
        u.setRoles(Set.of("teacher", "admin"));
        u.setPermissions(Set.of("system:user:assign-role"));
        return u;
    }

    private static HttpRequestMeta meta() {
        return new HttpRequestMeta("127.0.0.1", "JUnit", "Test");
    }

    private static UserQueryRow row(Long id, String userType) {
        UserQueryRow r = new UserQueryRow();
        r.setId(id);
        r.setUserType(userType);
        return r;
    }

    private static SysUser user(Long id, String userType) {
        SysUser u = new SysUser();
        u.setId(id);
        u.setUserType(userType);
        return u;
    }

    private static SysRole role(Long id, String code, String name, String desc) {
        SysRole r = new SysRole();
        r.setId(id);
        r.setRoleCode(code);
        r.setRoleName(name);
        r.setDescription(desc);
        return r;
    }
}
