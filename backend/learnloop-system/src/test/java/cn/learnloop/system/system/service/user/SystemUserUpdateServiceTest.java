package cn.learnloop.system.system.service.user;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.SystemErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.UpdateUserBO;
import cn.learnloop.system.system.domain.entity.SysStudentProfile;
import cn.learnloop.system.system.domain.entity.SysTeacherProfile;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import tools.jackson.databind.ObjectMapper;

import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SystemUserUpdateServiceTest {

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
    void jacksonDistinguishesOmittedFieldsExplicitNullAndUnknownFields() {
        UpdateUserBO bo = objectMapper.readValue("""
                {
                  "realName": "新姓名",
                  "mobile": null,
                  "studentProfile": { "major": null, "grade": "2024" }
                }
                """, UpdateUserBO.class);

        assertFalse(bo.isUsernamePresent());
        assertTrue(bo.isRealNamePresent());
        assertEquals("新姓名", bo.getRealName());
        assertFalse(bo.isCollegePresent());
        assertTrue(bo.isMobilePresent());
        assertNull(bo.getMobile());
        assertFalse(bo.isEmailPresent());
        assertFalse(bo.isRemarkPresent());
        assertTrue(bo.isStudentProfilePresent());
        assertNotNull(bo.getStudentProfile());
        assertTrue(bo.getStudentProfile().isMajorPresent());
        assertNull(bo.getStudentProfile().getMajor());
        assertTrue(bo.getStudentProfile().isGradePresent());
        assertEquals("2024", bo.getStudentProfile().getGrade());
        assertFalse(bo.getStudentProfile().isClassNamePresent());
        assertFalse(bo.isTeacherProfilePresent());
        assertFalse(bo.hasUnknownFields());

        UpdateUserBO nullProfile = objectMapper.readValue("{\"studentProfile\": null}", UpdateUserBO.class);
        assertTrue(nullProfile.isStudentProfilePresent());
        assertNull(nullProfile.getStudentProfile());

        UpdateUserBO restricted = objectMapper.readValue("{\"roles\":[\"admin\"]}", UpdateUserBO.class);
        assertTrue(restricted.hasUnknownFields());

        UpdateUserBO nestedUnknown = objectMapper.readValue(
                "{\"studentProfile\":{\"major\":\"CS\",\"hack\":1}}", UpdateUserBO.class);
        assertTrue(nestedUnknown.hasUnknownFields());
    }

    @Test
    void rejectsRestrictedFieldsRequiredNullsAndMismatchedProfiles() {
        LoginUser admin = buildActor(1L, "admin", Set.of("admin"));
        HttpRequestMeta meta = buildMeta();

        // Restricted/unknown fields rejected before DB lookup
        String[] badPayloads = {
                "{\"userType\":\"admin\"}",
                "{\"password\":\"NewStrongPassword123!\"}",
                "{\"passwordHash\":\"$2a$10$xxx\"}",
                "{\"roles\":[\"admin\"]}",
                "{\"status\":\"DISABLED\"}",
                "{\"avatarUrl\":\"https://evil.example/a.png\"}",
                "{\"mustChangePassword\":false}",
                "{\"credentialVersion\":99}",
                "{\"id\":\"999\"}",
                "{\"studentProfile\":{\"major\":\"CS\",\"extra\":true}}"
        };
        for (String json : badPayloads) {
            UpdateUserBO bo = objectMapper.readValue(json, UpdateUserBO.class);
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> service.updateUser(admin, 10L, bo, meta, "/api/web/system/users/10"));
            assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex.getCode(), json);
        }

        // Stub student target for field & mismatch checks
        when(sysUserMapper.selectUserDetailRowById(10L)).thenReturn(detailRow(10L, "2023001", "student"));
        when(sysRoleMapper.selectRoleCodesByUserId(10L)).thenReturn(List.of("student"));

        // Required fields explicit null or blank -> 400
        for (String json : new String[]{
                "{\"username\":null}",
                "{\"username\":\"   \"}",
                "{\"realName\":null}",
                "{\"realName\":\"   \"}"
        }) {
            UpdateUserBO bo = objectMapper.readValue(json, UpdateUserBO.class);
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> service.updateUser(admin, 10L, bo, meta, "/api/web/system/users/10"));
            assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex.getCode(), json);
        }

        // Mismatched profile (incl. null and empty object) -> 400
        for (String json : new String[]{
                "{\"teacherProfile\":{\"professionalTitle\":\"教授\"}}",
                "{\"teacherProfile\":null}",
                "{\"teacherProfile\":{}}"
        }) {
            UpdateUserBO bo = objectMapper.readValue(json, UpdateUserBO.class);
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> service.updateUser(admin, 10L, bo, meta, "/api/web/system/users/10"));
            assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex.getCode(), json);
        }

        // Independent admin cannot receive student or teacher profile (incl. null)
        when(sysUserMapper.selectUserDetailRowById(20L)).thenReturn(detailRow(20L, "adm2", "admin"));
        when(sysRoleMapper.selectRoleCodesByUserId(20L)).thenReturn(List.of("admin"));
        for (String json : new String[]{"{\"studentProfile\":null}", "{\"teacherProfile\":null}", "{\"studentProfile\":{}}"}) {
            UpdateUserBO bo = objectMapper.readValue(json, UpdateUserBO.class);
            ServiceException ex = assertThrows(ServiceException.class,
                    () -> service.updateUser(admin, 20L, bo, meta, "/api/web/system/users/20"));
            assertEquals(GlobalErrorCodeConstants.BAD_REQUEST.code(), ex.getCode(), json);
        }

        verify(userSessionRevocationService, never()).revokeAllUserSessionsInCurrentTx(any(), any(), any(), any());
    }

    @Test
    void ordinaryProfileUpdateClearsOptionalFieldsWithoutRevokingSessionsOrLoggingPii() {
        LoginUser admin = buildActor(1L, "admin", Set.of("admin"));
        HttpRequestMeta meta = buildMeta();

        when(sysUserMapper.selectUserDetailRowById(10L)).thenReturn(detailRow(10L, "2023001", "student"));
        when(sysRoleMapper.selectRoleCodesByUserId(10L)).thenReturn(List.of("student"));

        SysUser locked = userEntity(10L, "2023001", "旧姓名", "student");
        locked.setCollege("计算机学院");
        locked.setMobile("13800138000");
        locked.setEmail("old@example.edu.cn");
        locked.setRemark("敏感内部备注");
        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(locked);

        SysStudentProfile existingProfile = new SysStudentProfile();
        existingProfile.setUserId(10L);
        existingProfile.setMajor("软件工程");
        existingProfile.setGrade("2023");
        existingProfile.setClassName("一班");
        when(sysStudentProfileMapper.selectActiveByUserId(10L)).thenReturn(existingProfile);

        UpdateUserBO bo = objectMapper.readValue("""
                {
                  "mobile": null,
                  "email": "   ",
                  "remark": "新的秘密备注",
                  "studentProfile": { "major": null }
                }
                """, UpdateUserBO.class);

        service.updateUser(admin, 10L, bo, meta, "/api/web/system/users/10");

        verify(sysUserMapper).updateUserByAdmin(
                eq(10L),
                eq(false), isNull(),
                eq(false), isNull(),
                eq(false), isNull(),
                eq(true), isNull(),
                eq(true), isNull(),
                eq(true), eq("新的秘密备注"),
                eq("1"), any()
        );
        verify(sysStudentProfileMapper).updateStudentProfileByAdmin(
                eq(10L),
                eq(true), isNull(),
                eq(false), isNull(),
                eq(false), isNull(),
                eq("1"), any()
        );
        verify(userSessionRevocationService, never()).revokeAllUserSessionsInCurrentTx(any(), any(), any(), any());

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> detailCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).recordInCurrentTx(
                eq(AuditEventType.USER_UPDATED), eq(1L), eq(10L), eq(99L), eq("Web"),
                eq("127.0.0.1"), eq(true), eq("ADMIN_USER_UPDATED"), detailCaptor.capture());
        verify(auditLogService, never()).recordInCurrentTx(
                eq(AuditEventType.USERNAME_CHANGED), any(), any(), any(), any(), any(), anyBoolean(), any(), any());

        Map<String, Object> detail = detailCaptor.getValue();
        assertEquals("mobile,email,remark,major", detail.get("updatedFields"));
        String serialized = detail.toString();
        assertFalse(serialized.contains("新的秘密备注"));
        assertFalse(serialized.contains("13800138000"));
        assertFalse(serialized.contains("old@example.edu.cn"));
    }

    @Test
    void usernameChangeRevokesAllSessionsAndSameUsernameIsNoOp() {
        LoginUser admin = buildActor(1L, "admin", Set.of("admin"));
        HttpRequestMeta meta = buildMeta();

        when(sysUserMapper.selectUserDetailRowById(10L)).thenReturn(detailRow(10L, "t10001", "teacher"));
        when(sysRoleMapper.selectRoleCodesByUserId(10L)).thenReturn(List.of("teacher"));
        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(userEntity(10L, "t10001", "张老师", "teacher"));

        // Exact same username -> no-op, no revocation, no audit
        UpdateUserBO sameBo = objectMapper.readValue("{\"username\":\"  t10001  \"}", UpdateUserBO.class);
        service.updateUser(admin, 10L, sameBo, meta, "/api/web/system/users/10");
        verify(sysUserMapper, never()).updateUserByAdmin(
                any(), anyBoolean(), any(), anyBoolean(), any(), anyBoolean(), any(),
                anyBoolean(), any(), anyBoolean(), any(), anyBoolean(), any(), any(), any());
        verify(userSessionRevocationService, never()).revokeAllUserSessionsInCurrentTx(any(), any(), any(), any());

        // Case-only rename against self -> allowed, no self-conflict, revokes all sessions
        when(sysUserMapper.selectByNormalizedUsername("T10001")).thenReturn(userEntity(10L, "t10001", "张老师", "teacher"));
        when(userSessionRevocationService.revokeAllUserSessionsInCurrentTx(10L, 1L, "USERNAME_CHANGED", "127.0.0.1"))
                .thenReturn(2);

        UpdateUserBO renameBo = objectMapper.readValue("{\"username\":\"  T10001  \"}", UpdateUserBO.class);
        service.updateUser(admin, 10L, renameBo, meta, "/api/web/system/users/10");

        verify(userSessionRevocationService).revokeAllUserSessionsInCurrentTx(10L, 1L, "USERNAME_CHANGED", "127.0.0.1");
        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> detailCaptor = ArgumentCaptor.forClass(Map.class);
        verify(auditLogService).recordInCurrentTx(
                eq(AuditEventType.USERNAME_CHANGED), eq(1L), eq(10L), eq(99L), eq("Web"),
                eq("127.0.0.1"), eq(true), eq("ADMIN_USERNAME_CHANGED"), detailCaptor.capture());
        assertEquals("t10001", detailCaptor.getValue().get("oldUsername"));
        assertEquals("T10001", detailCaptor.getValue().get("newUsername"));
        assertEquals(2, detailCaptor.getValue().get("count"));
    }

    @Test
    void duplicateUsernameAndUniqueViolationMapTo101001AndNullProfileClearsTeacherRow() {
        LoginUser admin = buildActor(1L, "admin", Set.of("admin"));
        HttpRequestMeta meta = buildMeta();

        when(sysUserMapper.selectUserDetailRowById(10L)).thenReturn(detailRow(10L, "T10001", "teacher"));
        when(sysRoleMapper.selectRoleCodesByUserId(10L)).thenReturn(List.of("teacher"));
        when(sysUserMapper.selectByIdForUpdate(10L)).thenReturn(userEntity(10L, "T10001", "张老师", "teacher"));

        // Duplicate username owned by another user
        when(sysUserMapper.selectByNormalizedUsername("T10002")).thenReturn(userEntity(99L, "t10002", "李老师", "teacher"));
        UpdateUserBO dupBo = objectMapper.readValue("{\"username\":\"T10002\"}", UpdateUserBO.class);
        ServiceException dupEx = assertThrows(ServiceException.class,
                () -> service.updateUser(admin, 10L, dupBo, meta, "/api/web/system/users/10"));
        assertEquals(AuthErrorCodeConstants.USERNAME_EXISTS.code(), dupEx.getCode());

        // Concurrent PG 23505 unique violation
        when(sysUserMapper.selectByNormalizedUsername("T10003")).thenReturn(null);
        SQLException pgErr = new SQLException("duplicate key value violates unique constraint \"uk_sys_user_username_norm\"", "23505");
        doThrow(new DataIntegrityViolationException("dup", pgErr)).when(sysUserMapper).updateUserByAdmin(
                eq(10L), eq(true), eq("T10003"), anyBoolean(), any(), anyBoolean(), any(),
                anyBoolean(), any(), anyBoolean(), any(), anyBoolean(), any(), eq("1"), any());
        UpdateUserBO raceBo = objectMapper.readValue("{\"username\":\"T10003\"}", UpdateUserBO.class);
        ServiceException raceEx = assertThrows(ServiceException.class,
                () -> service.updateUser(admin, 10L, raceBo, meta, "/api/web/system/users/10"));
        assertEquals(AuthErrorCodeConstants.USERNAME_EXISTS.code(), raceEx.getCode());

        // teacherProfile: null clears professionalTitle on existing row
        SysTeacherProfile tp = new SysTeacherProfile();
        tp.setUserId(10L);
        tp.setProfessionalTitle("教授");
        when(sysTeacherProfileMapper.selectActiveByUserId(10L)).thenReturn(tp);
        UpdateUserBO clearTeacher = objectMapper.readValue("{\"teacherProfile\":null}", UpdateUserBO.class);
        service.updateUser(admin, 10L, clearTeacher, meta, "/api/web/system/users/10");
        verify(sysTeacherProfileMapper).updateTeacherProfileByAdmin(eq(10L), eq(true), isNull(), eq("1"), any());
    }

    @Test
    void dualRoleTeacherDeniedOnAdminTargetAndConcurrentRoleEscalation() {
        LoginUser dual = buildActor(2L, "teacher", Set.of("teacher", "admin"));
        HttpRequestMeta meta = buildMeta();

        when(sysUserMapper.selectUserDetailRowById(1L)).thenReturn(detailRow(1L, "admin_root", "admin"));
        when(sysRoleMapper.selectRoleCodesByUserId(1L)).thenReturn(List.of("admin"));

        UpdateUserBO bo = objectMapper.readValue("{\"realName\":\"篡改\"}", UpdateUserBO.class);
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.updateUser(dual, 1L, bo, meta, "/api/web/system/users/1"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED), eq(2L), eq(1L), eq(99L), eq("Web"),
                eq("127.0.0.1"), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any());

        // Missing user returns 101003
        when(sysUserMapper.selectUserDetailRowById(404L)).thenReturn(null);
        ServiceException notFound = assertThrows(ServiceException.class,
                () -> service.updateUser(dual, 404L, bo, meta, "/api/web/system/users/404"));
        assertEquals(SystemErrorCodeConstants.USER_NOT_FOUND.code(), notFound.getCode());

        // Concurrent escalation: non-admin pre-tx, gains admin role under lock -> 403 + independent audit outside tx
        when(sysUserMapper.selectUserDetailRowById(30L)).thenReturn(detailRow(30L, "T30", "teacher"));
        when(sysRoleMapper.selectRoleCodesByUserId(30L))
                .thenReturn(List.of("teacher"))
                .thenReturn(List.of("teacher", "admin"));
        when(sysUserMapper.selectByIdForUpdate(30L)).thenReturn(userEntity(30L, "T30", "教师30", "teacher"));

        ServiceException escalated = assertThrows(ServiceException.class,
                () -> service.updateUser(dual, 30L, bo, meta, "/api/web/system/users/30"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), escalated.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED), eq(2L), eq(30L), eq(99L), eq("Web"),
                eq("127.0.0.1"), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any());
        verify(sysUserMapper, never()).updateUserByAdmin(
                eq(30L), anyBoolean(), any(), anyBoolean(), any(), anyBoolean(), any(),
                anyBoolean(), any(), anyBoolean(), any(), anyBoolean(), any(), any(), any());
    }

    private static LoginUser buildActor(Long id, String userType, Set<String> roles) {
        LoginUser user = new LoginUser();
        user.setUserId(id);
        user.setSessionId(99L);
        user.setClientType("Web");
        user.setUserType(userType);
        user.setRoles(roles);
        return user;
    }

    private static HttpRequestMeta buildMeta() {
        return new HttpRequestMeta("127.0.0.1", "JUnit", "test-device");
    }

    private static UserQueryRow detailRow(Long id, String username, String userType) {
        UserQueryRow row = new UserQueryRow();
        row.setId(id);
        row.setUsername(username);
        row.setUserType(userType);
        row.setStatus("ENABLED");
        return row;
    }

    private static SysUser userEntity(Long id, String username, String realName, String userType) {
        SysUser user = new SysUser();
        user.setId(id);
        user.setUsername(username);
        user.setRealName(realName);
        user.setUserType(userType);
        user.setStatus("ENABLED");
        return user;
    }
}
