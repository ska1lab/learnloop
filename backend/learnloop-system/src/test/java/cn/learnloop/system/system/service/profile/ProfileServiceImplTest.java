package cn.learnloop.system.system.service.profile;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.UpdateProfileBO;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.vo.UserProfileVO;
import cn.learnloop.system.system.domain.vo.UserQueryRow;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.AuthRateLimiter;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.auth.PasswordPolicyValidator;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import cn.learnloop.system.system.service.user.UserProfileAssembler;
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
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProfileServiceImplTest {

    @Mock
    private SysUserMapper sysUserMapper;

    @Mock
    private SysRoleMapper sysRoleMapper;

    @Mock
    private AuditLogService auditLogService;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuthRateLimiter authRateLimiter;

    @Mock
    private UserSessionRevocationService userSessionRevocationService;

    @Mock
    private PlatformTransactionManager transactionManager;

    private ProfileServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new ProfileServiceImpl(
                sysUserMapper,
                sysRoleMapper,
                new UserProfileAssembler(),
                auditLogService,
                passwordEncoder,
                new PasswordPolicyValidator(),
                authRateLimiter,
                userSessionRevocationService,
                transactionManager
        );
    }

    @Test
    void returnsIdentityProfileWithoutRemark() {
        LoginUser student = actor(10L, "student", "Mobile", Set.of("student"));
        UserQueryRow row = new UserQueryRow();
        row.setId(10L);
        row.setUsername("2023001001");
        row.setRealName("王同学");
        row.setUserType("student");
        row.setStatus("ENABLED");
        row.setCollege("计算机学院");
        row.setRemark("仅管理员可见备注");
        row.setStudentProfileUserId(10L);
        row.setStudentMajor("软件工程");
        row.setStudentGrade("2023");
        row.setStudentClassName("一班");
        row.setCreateTime(LocalDateTime.of(2026, 12, 20, 8, 0, 0));

        when(sysUserMapper.selectUserDetailRowById(10L)).thenReturn(row);
        when(sysRoleMapper.selectRoleCodesByUserId(10L)).thenReturn(List.of("student"));

        UserProfileVO vo = service.getMyProfile(student);
        assertEquals("10", vo.getId());
        assertEquals("2023001001", vo.getUsername());
        assertNotNull(vo.getStudentProfile());
        assertEquals("软件工程", vo.getStudentProfile().getMajor());
        assertNull(vo.getTeacherProfile());
        assertEquals("2026-12-20T08:00:00Z", vo.getCreateTime());
    }

    @Test
    void updatesOnlyMobileAndAuditsFieldNamesWithoutPii() {
        LoginUser teacher = actor(2L, "teacher", "Web", Set.of("teacher"));
        teacher.setSessionId(99L);
        UpdateProfileBO bo = new UpdateProfileBO();
        bo.setMobile(" 13800138000 ");

        when(sysUserMapper.updateMyContactInfo(eq(2L), eq(true), eq("13800138000"), eq(false), eq(null), eq("2"), any()))
                .thenReturn(1);

        service.updateMyProfile(teacher, bo, new HttpRequestMeta("127.0.0.1", "JUnit", "JUnit"), "/api/web/profile");

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> detailCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).recordInCurrentTx(
                eq(AuditEventType.USER_UPDATED),
                eq(2L),
                eq(2L),
                eq(99L),
                eq("Web"),
                eq("127.0.0.1"),
                eq(true),
                eq("SELF_PROFILE_UPDATED"),
                detailCaptor.capture()
        );
        assertEquals("mobile", detailCaptor.getValue().get("updatedFields"));
        assertTrue(!detailCaptor.getValue().toString().contains("13800138000"));
    }

    @Test
    void clearsOptionalContactFieldsOnNullOrBlank() {
        LoginUser student = actor(10L, "student", "Mobile", Set.of("student"));
        UpdateProfileBO bo = new UpdateProfileBO();
        bo.setMobile(null);
        bo.setEmail("   ");

        when(sysUserMapper.updateMyContactInfo(eq(10L), eq(true), eq(null), eq(true), eq(null), eq("10"), any()))
                .thenReturn(1);

        service.updateMyProfile(student, bo, null, "/api/mobile/profile");
        verify(sysUserMapper).updateMyContactInfo(eq(10L), eq(true), eq(null), eq(true), eq(null), eq("10"), any());
    }

    @Test
    void rejectsUnknownOrRestrictedFieldsAndInvalidFormats() {
        LoginUser student = actor(10L, "student", "Mobile", Set.of("student"));

        UpdateProfileBO restricted = new UpdateProfileBO();
        restricted.recordUnknownField("roles", List.of("admin"));
        ServiceException ex1 = assertThrows(ServiceException.class,
                () -> service.updateMyProfile(student, restricted, null, "/api/mobile/profile"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex1.getCode());

        UpdateProfileBO badMobile = new UpdateProfileBO();
        badMobile.setMobile("12345");
        ServiceException ex2 = assertThrows(ServiceException.class,
                () -> service.updateMyProfile(student, badMobile, null, "/api/mobile/profile"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex2.getCode());

        UpdateProfileBO badEmail = new UpdateProfileBO();
        badEmail.setEmail("a..b@example.com");
        ServiceException ex3 = assertThrows(ServiceException.class,
                () -> service.updateMyProfile(student, badEmail, null, "/api/mobile/profile"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex3.getCode());

        UpdateProfileBO badDomain = new UpdateProfileBO();
        badDomain.setEmail("user@-example.com");
        ServiceException ex4 = assertThrows(ServiceException.class,
                () -> service.updateMyProfile(student, badDomain, null, "/api/mobile/profile"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex4.getCode());

        verifyNoInteractions(sysUserMapper, auditLogService);
    }

    @Test
    void treatsEmptyPatchAsNoOp() {
        LoginUser admin = actor(1L, "admin", "Web", Set.of("admin"));
        service.updateMyProfile(admin, new UpdateProfileBO(), null, "/api/web/profile");
        verifyNoInteractions(sysUserMapper, auditLogService);
    }

    private static LoginUser actor(Long id, String userType, String clientType, Set<String> roles) {
        LoginUser user = new LoginUser();
        user.setUserId(id);
        user.setUserType(userType);
        user.setClientType(clientType);
        user.setRoles(roles);
        return user;
    }
}
