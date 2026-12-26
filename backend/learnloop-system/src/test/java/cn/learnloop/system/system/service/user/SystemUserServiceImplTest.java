package cn.learnloop.system.system.service.user;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.SystemErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.UserPageFilter;
import cn.learnloop.system.system.domain.bo.UserPageQueryBO;
import cn.learnloop.system.system.domain.vo.UserQueryRow;
import cn.learnloop.system.system.domain.vo.UserRoleCodeRow;
import cn.learnloop.system.system.domain.vo.UserSummaryVO;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysStudentProfileMapper;
import cn.learnloop.system.system.mapper.SysTeacherProfileMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.mapper.SysUserRoleMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.TemporaryPasswordGenerator;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SystemUserServiceImplTest {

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

    @Mock
    private PlatformTransactionManager transactionManager;

    private SystemUserServiceImpl service;

    @BeforeEach
    void setUp() {
        ManagementScopeGuard guard = new ManagementScopeGuard(auditLogService);
        UserProfileAssembler assembler = new UserProfileAssembler();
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
                transactionManager,
                new UserCreationSupport(sysUserMapper, sysStudentProfileMapper, sysTeacherProfileMapper,
                        sysUserRoleMapper, passwordEncoder, temporaryPasswordGenerator),
                java.time.Clock.systemUTC(),
                List.of()
        );
    }

    @Test
    void escapesLikeWildcardsAndBatchMapsRoles() {
        LoginUser admin = buildActor(1L, "admin", Set.of("admin"));
        UserPageQueryBO query = new UserPageQueryBO();
        query.setPageNo(2);
        query.setPageSize(10);
        query.setKeyword("  a%_\\b  ");
        query.setUserType("student");
        query.setStatus("ENABLED");
        query.setRoleCode("student");
        query.setCollege("计算机");
        query.setGrade(" 2023 ");

        UserQueryRow row = new UserQueryRow();
        row.setId(101L);
        row.setUsername("2023001");
        row.setRealName("测试学生");
        row.setUserType("student");
        row.setStatus("ENABLED");
        row.setCreateTime(LocalDateTime.of(2026, 12, 24, 8, 30, 0));
        row.setStudentProfileUserId(101L);
        row.setStudentMajor("软件工程");
        row.setStudentGrade("2023");
        row.setStudentClassName("一班");

        UserRoleCodeRow roleRow = new UserRoleCodeRow();
        roleRow.setUserId(101L);
        roleRow.setRoleCode("student");

        when(sysUserMapper.countUserPage(any(), eq("ALL"))).thenReturn(11L);
        when(sysUserMapper.selectUserPage(any(), eq("ALL"), eq(10L), eq(10))).thenReturn(List.of(row));
        when(sysRoleMapper.selectRoleCodesByUserIds(List.of(101L))).thenReturn(List.of(roleRow));

        PageResult<UserSummaryVO> result = service.pageUsers(admin, query, null, "/api/web/system/users");
        assertEquals(11L, result.getTotal());
        assertEquals(1, result.getList().size());
        UserSummaryVO vo = result.getList().getFirst();
        assertEquals("101", vo.getId());
        assertEquals(List.of("student"), vo.getRoles());
        assertNotNull(vo.getStudentProfile());
        assertEquals("软件工程", vo.getStudentProfile().getMajor());
        assertNull(vo.getTeacherProfile());
        assertEquals("2026-12-24T08:30:00Z", vo.getCreateTime());

        ArgumentCaptor<UserPageFilter> filterCaptor = ArgumentCaptor.forClass(UserPageFilter.class);
        verify(sysUserMapper).countUserPage(filterCaptor.capture(), eq("ALL"));
        assertEquals("%a\\%\\_\\\\b%", filterCaptor.getValue().getKeywordPattern());
        assertEquals("2023", filterCaptor.getValue().getGrade());
    }

    @Test
    void shortCircuitsWhenCountIsZero() {
        LoginUser dualTeacher = buildActor(2L, "teacher", Set.of("teacher", "admin"));
        UserPageQueryBO query = new UserPageQueryBO();
        query.setRoleCode("admin");
        when(sysUserMapper.countUserPage(any(), eq("NON_ADMIN_USERS"))).thenReturn(0L);

        PageResult<UserSummaryVO> result = service.pageUsers(dualTeacher, query, null, "/api/web/system/users");
        assertEquals(0L, result.getTotal());
        assertTrue(result.getList().isEmpty());
        verify(sysUserMapper, never()).selectUserPage(any(), any(), any(Long.class), any(Integer.class));
        verify(sysRoleMapper, never()).selectRoleCodesByUserIds(any());
    }

    @Test
    void rejectsInvalidEnumFilters() {
        LoginUser admin = buildActor(1L, "admin", Set.of("admin"));

        UserPageQueryBO badType = new UserPageQueryBO();
        badType.setUserType("root");
        ServiceException ex1 = assertThrows(ServiceException.class, () -> service.pageUsers(admin, badType, null, "/api/web/system/users"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex1.getCode());

        UserPageQueryBO badStatus = new UserPageQueryBO();
        badStatus.setStatus("ACTIVE");
        ServiceException ex2 = assertThrows(ServiceException.class, () -> service.pageUsers(admin, badStatus, null, "/api/web/system/users"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex2.getCode());

        UserPageQueryBO badRole = new UserPageQueryBO();
        badRole.setRoleCode("superadmin");
        ServiceException ex3 = assertThrows(ServiceException.class, () -> service.pageUsers(admin, badRole, null, "/api/web/system/users"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex3.getCode());
    }

    @Test
    void rejectsAndAuditsNonAdminActorCallingPageUsersAndDetailWithoutProbingDb() {
        LoginUser teacher = buildActor(3L, "teacher", Set.of("teacher"));
        ServiceException listEx = assertThrows(ServiceException.class,
                () -> service.pageUsers(teacher, new UserPageQueryBO(), null, "/api/web/system/users"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), listEx.getCode());

        ServiceException detailEx = assertThrows(ServiceException.class,
                () -> service.getUserDetail(teacher, 999L, null, "/api/web/system/users/999"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), detailEx.getCode());
        verify(sysUserMapper, never()).selectUserDetailRowById(any());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED),
                eq(3L), eq(null), any(), any(), any(), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"),
                org.mockito.ArgumentMatchers.argThat(m -> "/api/web/system/users".equals(m.get("path")))
        );
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED),
                eq(3L), eq(null), any(), any(), any(), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"),
                org.mockito.ArgumentMatchers.argThat(m -> "/api/web/system/users/999".equals(m.get("path")))
        );
    }

    @Test
    void returnsUserNotFoundErrorCodeWhenDetailMissing() {
        LoginUser admin = buildActor(1L, "admin", Set.of("admin"));
        when(sysUserMapper.selectUserDetailRowById(999L)).thenReturn(null);

        ServiceException ex = assertThrows(ServiceException.class, () ->
                service.getUserDetail(admin, 999L, null, "/api/web/system/users/999"));
        assertEquals(SystemErrorCodeConstants.USER_NOT_FOUND.code(), ex.getCode());
    }

    private static LoginUser buildActor(Long id, String userType, Set<String> roles) {
        LoginUser user = new LoginUser();
        user.setUserId(id);
        user.setUserType(userType);
        user.setRoles(roles);
        return user;
    }
}
