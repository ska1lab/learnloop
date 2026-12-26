package cn.learnloop.system.system.service.user;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.CreateUserBO;
import cn.learnloop.system.system.domain.entity.SysRole;
import cn.learnloop.system.system.domain.entity.SysStudentProfile;
import cn.learnloop.system.system.domain.entity.SysTeacherProfile;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.vo.CreateUserVO;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysStudentProfileMapper;
import cn.learnloop.system.system.mapper.SysTeacherProfileMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.mapper.SysUserRoleMapper;
import cn.learnloop.system.system.service.UsernameNormalizer;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.TemporaryPasswordGenerator;
import cn.learnloop.system.system.service.auth.UserSessionRevocationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.sql.SQLException;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SystemUserCreateServiceTest {

    private static final String TEMP_PASS = "AbcDefGhjKmnPqrs2345";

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
    void validatesAndNormalizesUsernamePreservingLeadingZerosAndCase() {
        assertEquals("002026001", UsernameNormalizer.validateAndNormalizeForStorage("  002026001  "));
        assertEquals("T10086", UsernameNormalizer.validateAndNormalizeForStorage(" T10086 "));
        assertEquals("a.b_c-1", UsernameNormalizer.validateAndNormalizeForStorage("a.b_c-1"));

        assertThrows(ServiceException.class, () -> UsernameNormalizer.validateAndNormalizeForStorage(""));
        assertThrows(ServiceException.class, () -> UsernameNormalizer.validateAndNormalizeForStorage("ab"));
        assertThrows(ServiceException.class, () -> UsernameNormalizer.validateAndNormalizeForStorage("a".repeat(65)));
        assertThrows(ServiceException.class, () -> UsernameNormalizer.validateAndNormalizeForStorage("user name"));
        assertThrows(ServiceException.class, () -> UsernameNormalizer.validateAndNormalizeForStorage("用户001"));
        assertThrows(ServiceException.class, () -> UsernameNormalizer.validateAndNormalizeForStorage("..."));
    }

    @Test
    void createsStudentPreservingLeadingZerosAndMasksPasswordInToStringAndAudit() {
        LoginUser admin = buildActor(1L, "admin", Set.of("admin"));
        CreateUserBO bo = new CreateUserBO();
        bo.setUsername("  002026001  ");
        bo.setRealName("  新生甲 ");
        bo.setUserType("student");
        bo.setCollege("计算机学院");
        bo.setMobile("13800138000");
        bo.setEmail("stu@example.edu.cn");
        bo.setRemark("仅管理员可见备注");
        CreateUserBO.StudentProfileInput stu = new CreateUserBO.StudentProfileInput();
        stu.setMajor("软件工程");
        stu.setGrade("2026");
        stu.setClassName("一班");
        bo.setStudentProfile(stu);

        SysRole role = new SysRole();
        role.setId(10L);
        role.setRoleCode("student");

        when(sysUserMapper.selectByNormalizedUsername("002026001")).thenReturn(null);
        when(sysRoleMapper.selectByRoleCode("student")).thenReturn(role);
        when(temporaryPasswordGenerator.generate()).thenReturn(TEMP_PASS);
        when(passwordEncoder.encode(TEMP_PASS)).thenReturn("$2a$10$encoded");
        doAnswer(invocation -> {
            SysUser u = invocation.getArgument(0);
            u.setId(501L);
            return 1;
        }).when(sysUserMapper).insert(any(SysUser.class));

        CreateUserVO vo = service.createUser(admin, bo, null, "/api/web/system/users");

        assertEquals("501", vo.getId());
        assertEquals("002026001", vo.getUsername());
        assertEquals(TEMP_PASS, vo.getTemporaryPassword());
        assertFalse(vo.toString().contains(TEMP_PASS), "VO toString must mask temporaryPassword");

        ArgumentCaptor<SysUser> userCaptor = ArgumentCaptor.forClass(SysUser.class);
        verify(sysUserMapper).insert(userCaptor.capture());
        SysUser saved = userCaptor.getValue();
        assertEquals("002026001", saved.getUsername());
        assertEquals("新生甲", saved.getRealName());
        assertEquals("ENABLED", saved.getStatus());
        assertEquals(Boolean.TRUE, saved.getMustChangePassword());
        assertEquals(1L, saved.getCredentialVersion());
        assertEquals("$2a$10$encoded", saved.getPasswordHash());

        verify(sysStudentProfileMapper).insert(any(SysStudentProfile.class));
        verify(sysTeacherProfileMapper, never()).insert(any(SysTeacherProfile.class));
        verify(sysUserRoleMapper).insertIgnore(501L, 10L);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> detailCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).recordInCurrentTx(
                eq(AuditEventType.USER_CREATED),
                eq(1L), eq(501L), any(), any(), any(), eq(true), eq(null),
                detailCaptor.capture()
        );
        Map<String, Object> detail = detailCaptor.getValue();
        assertEquals("002026001", detail.get("username"));
        assertEquals("student", detail.get("userType"));
        assertEquals("student", detail.get("roleCode"));
        assertFalse(detail.containsKey("mobile"));
        assertFalse(detail.containsKey("email"));
        assertFalse(detail.containsKey("remark"));
        assertFalse(detail.toString().contains(TEMP_PASS));
    }

    @Test
    void rejectsUnknownFieldsAndMismatchedIdentityProfiles() {
        LoginUser admin = buildActor(1L, "admin", Set.of("admin"));

        CreateUserBO withUnknown = baseStudentBO();
        withUnknown.captureUnknownField("roles", Set.of("admin"));
        ServiceException ex1 = assertThrows(ServiceException.class,
                () -> service.createUser(admin, withUnknown, null, "/api/web/system/users"));
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex1.getCode());

        CreateUserBO studentWithTeacher = baseStudentBO();
        studentWithTeacher.setTeacherProfile(new CreateUserBO.TeacherProfileInput());
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(),
                assertThrows(ServiceException.class,
                        () -> service.createUser(admin, studentWithTeacher, null, "/api/web/system/users")).getCode());

        CreateUserBO teacherWithStudent = new CreateUserBO();
        teacherWithStudent.setUsername("T9001");
        teacherWithStudent.setRealName("张老师");
        teacherWithStudent.setUserType("teacher");
        teacherWithStudent.setStudentProfile(new CreateUserBO.StudentProfileInput());
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(),
                assertThrows(ServiceException.class,
                        () -> service.createUser(admin, teacherWithStudent, null, "/api/web/system/users")).getCode());

        CreateUserBO adminWithStudent = new CreateUserBO();
        adminWithStudent.setUsername("admin_x");
        adminWithStudent.setRealName("管理员");
        adminWithStudent.setUserType("admin");
        adminWithStudent.setStudentProfile(new CreateUserBO.StudentProfileInput());
        assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(),
                assertThrows(ServiceException.class,
                        () -> service.createUser(admin, adminWithStudent, null, "/api/web/system/users")).getCode());

        verify(sysUserMapper, never()).insert(any(SysUser.class));
    }

    @Test
    void rejectsNonAdminAndDualRoleTeacherCreatingIndependentAdminWithScopeAudit() {
        LoginUser normalTeacher = buildActor(2L, "teacher", Set.of("teacher"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(),
                assertThrows(ServiceException.class,
                        () -> service.createUser(normalTeacher, baseStudentBO(), null, "/api/web/system/users")).getCode());

        LoginUser dualTeacher = buildActor(3L, "teacher", Set.of("teacher", "admin"));
        CreateUserBO newAdmin = new CreateUserBO();
        newAdmin.setUsername("new_admin");
        newAdmin.setRealName("新管理员");
        newAdmin.setUserType("admin");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.createUser(dualTeacher, newAdmin, null, "/api/web/system/users"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED),
                eq(3L), eq(null), any(), any(), any(), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"),
                org.mockito.ArgumentMatchers.argThat(m -> "admin".equals(m.get("userType")))
        );
        verify(sysUserMapper, never()).insert(any(SysUser.class));
    }

    @Test
    void mapsDuplicateAndConcurrentUniqueViolationsToUsernameExists() {
        LoginUser admin = buildActor(1L, "admin", Set.of("admin"));
        CreateUserBO bo = baseStudentBO();

        when(sysUserMapper.selectByNormalizedUsername("002026099")).thenReturn(new SysUser());
        assertEquals(AuthErrorCodeConstants.USERNAME_EXISTS.code(),
                assertThrows(ServiceException.class,
                        () -> service.createUser(admin, bo, null, "/api/web/system/users")).getCode());

        SysRole role = new SysRole();
        role.setId(10L);
        role.setRoleCode("student");
        when(sysUserMapper.selectByNormalizedUsername("002026099")).thenReturn(null);
        when(sysRoleMapper.selectByRoleCode("student")).thenReturn(role);
        when(temporaryPasswordGenerator.generate()).thenReturn(TEMP_PASS);
        when(passwordEncoder.encode(TEMP_PASS)).thenReturn("$2a$10$encoded");

        doThrow(new DuplicateKeyException("duplicate")).when(sysUserMapper).insert(any(SysUser.class));
        assertEquals(AuthErrorCodeConstants.USERNAME_EXISTS.code(),
                assertThrows(ServiceException.class,
                        () -> service.createUser(admin, bo, null, "/api/web/system/users")).getCode());

        SQLException pg23505 = new SQLException("duplicate key value violates unique constraint \"uk_sys_user_username_norm\"", "23505");
        doThrow(new DataIntegrityViolationException("unique", pg23505)).when(sysUserMapper).insert(any(SysUser.class));
        assertEquals(AuthErrorCodeConstants.USERNAME_EXISTS.code(),
                assertThrows(ServiceException.class,
                        () -> service.createUser(admin, bo, null, "/api/web/system/users")).getCode());
    }

    @Test
    void propagatesAuditFailureSoTransactionRollsBack() {
        LoginUser admin = buildActor(1L, "admin", Set.of("admin"));
        CreateUserBO bo = baseStudentBO();

        SysRole role = new SysRole();
        role.setId(10L);
        role.setRoleCode("student");
        when(sysUserMapper.selectByNormalizedUsername("002026099")).thenReturn(null);
        when(sysRoleMapper.selectByRoleCode("student")).thenReturn(role);
        when(temporaryPasswordGenerator.generate()).thenReturn(TEMP_PASS);
        when(passwordEncoder.encode(TEMP_PASS)).thenReturn("$2a$10$encoded");
        doAnswer(invocation -> {
            SysUser u = invocation.getArgument(0);
            u.setId(777L);
            return 1;
        }).when(sysUserMapper).insert(any(SysUser.class));
        doThrow(new RuntimeException("audit db down"))
                .when(auditLogService).recordInCurrentTx(any(), any(), any(), any(), any(), any(), eq(true), any(), any());

        RuntimeException ex = assertThrows(RuntimeException.class,
                () -> service.createUser(admin, bo, null, "/api/web/system/users"));
        assertTrue(ex.getMessage().contains("audit db down"));
    }

    private static CreateUserBO baseStudentBO() {
        CreateUserBO bo = new CreateUserBO();
        bo.setUsername("002026099");
        bo.setRealName("测试学生");
        bo.setUserType("student");
        return bo;
    }

    private static LoginUser buildActor(Long id, String userType, Set<String> roles) {
        LoginUser user = new LoginUser();
        user.setUserId(id);
        user.setUserType(userType);
        user.setRoles(roles);
        return user;
    }
}
