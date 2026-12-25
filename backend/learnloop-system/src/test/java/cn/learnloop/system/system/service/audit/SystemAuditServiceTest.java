package cn.learnloop.system.system.service.audit;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.domain.bo.AuditLogPageFilter;
import cn.learnloop.system.system.domain.bo.AuditLogPageQueryBO;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.vo.AuditLogDetailVO;
import cn.learnloop.system.system.domain.vo.AuditLogQueryRow;
import cn.learnloop.system.system.domain.vo.AuditLogSummaryVO;
import cn.learnloop.system.system.mapper.SysAuditMapper;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.user.ManagementScopeGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class SystemAuditServiceTest {

    @Mock
    private SysAuditMapper sysAuditMapper;
    @Mock
    private AuditLogService auditLogService;
    @Mock
    private PlatformTransactionManager transactionManager;

    private SystemAuditServiceImpl service;
    private SystemAuditServiceImpl serviceWithRealSanitizer;

    private final LoginUser adminActor = actor(1L, 10L, "admin", Set.of("admin"));
    private final LoginUser dualTeacherActor = actor(2L, 20L, "teacher", Set.of("teacher", "admin"));
    private final LoginUser plainTeacherActor = actor(3L, 30L, "teacher", Set.of("teacher"));
    private final HttpRequestMeta meta = new HttpRequestMeta("192.168.10.22", "Chrome/131 Windows", "Chrome");

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        ManagementScopeGuard scopeGuard = new ManagementScopeGuard(auditLogService);
        service = new SystemAuditServiceImpl(sysAuditMapper, scopeGuard, auditLogService, objectMapper);

        AuditLogService realSanitizerService = new AuditLogService(sysAuditMapper, objectMapper, transactionManager);
        ManagementScopeGuard realScopeGuard = new ManagementScopeGuard(realSanitizerService);
        serviceWithRealSanitizer = new SystemAuditServiceImpl(sysAuditMapper, realScopeGuard, realSanitizerService, objectMapper);
    }

    @Test
    void validatesQueryFiltersStrictly() {
        AuditLogPageQueryBO badActor = new AuditLogPageQueryBO();
        badActor.setActorUserId(0L);
        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.pageAuditLogs(adminActor, badActor, meta, "/api/web/system/audit-logs")).getCode());

        AuditLogPageQueryBO badTarget = new AuditLogPageQueryBO();
        badTarget.setTargetUserId(-5L);
        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.pageAuditLogs(adminActor, badTarget, meta, "/api/web/system/audit-logs")).getCode());

        AuditLogPageQueryBO badEvent = new AuditLogPageQueryBO();
        badEvent.setEventType("UNKNOWN_EVENT");
        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.pageAuditLogs(adminActor, badEvent, meta, "/api/web/system/audit-logs")).getCode());

        AuditLogPageQueryBO badResult = new AuditLogPageQueryBO();
        badResult.setResult("PARTIAL");
        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.pageAuditLogs(adminActor, badResult, meta, "/api/web/system/audit-logs")).getCode());

        AuditLogPageQueryBO badTime = new AuditLogPageQueryBO();
        badTime.setOccurredFrom("not-iso");
        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.pageAuditLogs(adminActor, badTime, meta, "/api/web/system/audit-logs")).getCode());

        AuditLogPageQueryBO inverted = new AuditLogPageQueryBO();
        inverted.setOccurredFrom("2026-12-25T12:00:00Z");
        inverted.setOccurredTo("2026-12-25T11:00:00Z");
        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.pageAuditLogs(adminActor, inverted, meta, "/api/web/system/audit-logs")).getCode());

        assertEquals(400, assertThrows(ServiceException.class,
                () -> service.getAuditLogDetail(adminActor, 0L, meta, "/api/web/system/audit-logs/0")).getCode());
    }

    @Test
    void rejectsActorWithoutManagementScopeAndRecordsAudit() {
        ServiceException ex = assertThrows(ServiceException.class,
                () -> service.pageAuditLogs(plainTeacherActor, new AuditLogPageQueryBO(), meta, "/api/web/system/audit-logs"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED), eq(3L), isNull(), eq(30L),
                any(), any(), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any());
    }

    @Test
    void passesExactWhitelistAndActorIdForDualRoleTeacherAndEscapesKeywords() {
        AuditLogPageQueryBO query = new AuditLogPageQueryBO();
        query.setPageNo(2);
        query.setPageSize(5);
        query.setActorKeyword("T_100%");
        query.setTargetKeyword("stu\\01");
        query.setEventType("USER_UPDATED");
        query.setResult("SUCCESS");
        query.setOccurredFrom("2026-12-20T00:00:00Z");
        query.setOccurredTo("2026-12-25T23:59:59Z");

        AuditLogQueryRow row = sampleRow(101L, "192.168.10.22", null);
        when(sysAuditMapper.countManagedAuditLogs(
                any(AuditLogPageFilter.class), eq("NON_ADMIN_USERS"), eq(2L),
                eq(SystemAuditServiceImpl.DUAL_ROLE_TEACHER_ALLOWED_EVENT_TYPES)))
                .thenReturn(6L);
        when(sysAuditMapper.selectManagedAuditLogPage(
                any(AuditLogPageFilter.class), eq("NON_ADMIN_USERS"), eq(2L),
                eq(SystemAuditServiceImpl.DUAL_ROLE_TEACHER_ALLOWED_EVENT_TYPES), eq(5L), eq(5)))
                .thenReturn(List.of(row));

        PageResult<AuditLogSummaryVO> result = service.pageAuditLogs(
                dualTeacherActor, query, meta, "/api/web/system/audit-logs");
        assertEquals(6L, result.getTotal());
        assertEquals(1, result.getList().size());
        assertEquals("101", result.getList().get(0).getId());
        assertEquals("192.168.*.*", result.getList().get(0).getMaskedIp());
        assertEquals("2026-12-24T08:00:00Z", result.getList().get(0).getOccurredAt());

        assertEquals(List.of(
                "USER_CREATED", "USER_IMPORTED", "USER_UPDATED", "USERNAME_CHANGED",
                "USER_ENABLED", "USER_DISABLED", "PASSWORD_RESET"
        ), SystemAuditServiceImpl.DUAL_ROLE_TEACHER_ALLOWED_EVENT_TYPES);

        ArgumentCaptor<AuditLogPageFilter> filterCap = ArgumentCaptor.forClass(AuditLogPageFilter.class);
        verify(sysAuditMapper).countManagedAuditLogs(
                filterCap.capture(), eq("NON_ADMIN_USERS"), eq(2L),
                eq(SystemAuditServiceImpl.DUAL_ROLE_TEACHER_ALLOWED_EVENT_TYPES));
        assertEquals("%T\\_100\\%%", filterCap.getValue().getActorKeywordPattern());
        assertEquals("%stu\\\\01%", filterCap.getValue().getTargetKeywordPattern());
        assertEquals("USER_UPDATED", filterCap.getValue().getEventType());
        assertEquals("SUCCESS", filterCap.getValue().getResult());
    }

    @Test
    void returns403WithoutTargetLeakForDualRoleTeacherAnd404ForIndependentAdmin() {
        when(sysAuditMapper.selectManagedAuditLogById(eq(999L), eq("ALL"), eq(1L), eq(List.of())))
                .thenReturn(null);
        ServiceException notFound = assertThrows(ServiceException.class,
                () -> service.getAuditLogDetail(adminActor, 999L, meta, "/api/web/system/audit-logs/999"));
        assertEquals(GlobalErrorCodeConstants.NOT_FOUND.code(), notFound.getCode());

        when(sysAuditMapper.selectManagedAuditLogById(
                eq(888L), eq("NON_ADMIN_USERS"), eq(2L),
                eq(SystemAuditServiceImpl.DUAL_ROLE_TEACHER_ALLOWED_EVENT_TYPES)))
                .thenReturn(null);
        ServiceException forbidden = assertThrows(ServiceException.class,
                () -> service.getAuditLogDetail(dualTeacherActor, 888L, meta, "/api/web/system/audit-logs/888"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), forbidden.getCode());
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.MANAGEMENT_SCOPE_DENIED), eq(2L), isNull(), eq(20L),
                any(), any(), eq(false), eq("TARGET_OUT_OF_MANAGEMENT_SCOPE"), any());
    }

    @Test
    void sanitizesDetailAndMasksIpv6AndLoopbackOnRead() {
        AuditLogQueryRow row = sampleRow(
                201L,
                "2001:db8:abcd:0012::1",
                "{\"username\":\"stu01\",\"reason\":\"ADMIN_USER_UPDATED\",\"passwordHash\":\"secret-hash\","
                        + "\"accessToken\":\"tok\",\"clientSecret\":\"sec\",\"unknownKey\":\"drop\"}"
        );
        when(sysAuditMapper.selectManagedAuditLogById(eq(201L), eq("ALL"), eq(1L), eq(List.of())))
                .thenReturn(row);

        AuditLogDetailVO detail = serviceWithRealSanitizer.getAuditLogDetail(
                adminActor, 201L, meta, "/api/web/system/audit-logs/201");
        assertEquals("2001:db8:*:*", detail.getMaskedIp());
        assertNotNull(detail.getDetail());
        assertEquals(Map.of("username", "stu01", "reason", "ADMIN_USER_UPDATED"), detail.getDetail());
        assertFalse(detail.getDetail().containsKey("passwordHash"));
        assertFalse(detail.getDetail().containsKey("accessToken"));
        assertFalse(detail.getDetail().containsKey("clientSecret"));
        assertFalse(detail.getDetail().containsKey("unknownKey"));

        AuditLogQueryRow loopbackRow = sampleRow(202L, "::1", "{}");
        when(sysAuditMapper.selectManagedAuditLogById(eq(202L), eq("ALL"), eq(1L), eq(List.of())))
                .thenReturn(loopbackRow);
        AuditLogDetailVO loopbackDetail = serviceWithRealSanitizer.getAuditLogDetail(
                adminActor, 202L, meta, "/api/web/system/audit-logs/202");
        assertEquals("::*", loopbackDetail.getMaskedIp());
        assertEquals(Map.of(), loopbackDetail.getDetail());
        assertNull(loopbackDetail.getSessionId());

        // Malformed detail JSON must surface explicit error instead of returning an empty map
        AuditLogQueryRow corruptRow = sampleRow(203L, "::1", "not-valid-json");
        when(sysAuditMapper.selectManagedAuditLogById(eq(203L), eq("ALL"), eq(1L), eq(List.of())))
                .thenReturn(corruptRow);
        ServiceException parseEx = assertThrows(ServiceException.class,
                () -> serviceWithRealSanitizer.getAuditLogDetail(
                        adminActor, 203L, meta, "/api/web/system/audit-logs/203"));
        assertEquals(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR.code(), parseEx.getCode());
    }

    @Test
    void mapsDatabaseFailureTo503() {
        when(sysAuditMapper.countManagedAuditLogs(any(), any(), any(), any()))
                .thenThrow(new QueryTimeoutException("pg unavailable"));
        assertEquals(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE.code(), assertThrows(ServiceException.class,
                () -> service.pageAuditLogs(adminActor, new AuditLogPageQueryBO(), meta, "/api/web/system/audit-logs")).getCode());

        when(sysAuditMapper.selectManagedAuditLogById(any(), any(), any(), any()))
                .thenThrow(new QueryTimeoutException("pg unavailable"));
        assertEquals(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE.code(), assertThrows(ServiceException.class,
                () -> service.getAuditLogDetail(adminActor, 1L, meta, "/api/web/system/audit-logs/1")).getCode());
    }

    private static AuditLogQueryRow sampleRow(Long id, String ip, String detailJson) {
        AuditLogQueryRow row = new AuditLogQueryRow();
        row.setId(id);
        row.setEventId("evt-" + id);
        row.setEventType("USER_UPDATED");
        row.setActorUserId(2L);
        row.setActorUsername("T10002");
        row.setActorRealName("李老师");
        row.setActorUserType("teacher");
        row.setTargetUserId(10L);
        row.setTargetUsername("2026001001");
        row.setTargetRealName("张同学");
        row.setTargetUserType("student");
        row.setSessionId(null);
        row.setClientType("Web");
        row.setIpAddress(ip);
        row.setResult("SUCCESS");
        row.setReasonCode("ADMIN_USER_UPDATED");
        row.setDetailJson(detailJson);
        row.setOccurredAt(LocalDateTime.of(2026, 12, 24, 8, 0, 0));
        return row;
    }

    private static LoginUser actor(Long userId, Long sessionId, String userType, Set<String> roles) {
        LoginUser u = new LoginUser();
        u.setUserId(userId);
        u.setSessionId(sessionId);
        u.setClientType("Web");
        u.setUserType(userType);
        u.setRoles(roles);
        u.setPermissions(Set.of("system:audit:list", "system:audit:query"));
        return u;
    }
}
