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
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.session.SessionDisplaySanitizer;
import cn.learnloop.system.system.service.user.ManagementScope;
import cn.learnloop.system.system.service.user.ManagementScopeGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 安全审计只读查询服务实现。
 * <p>不标注 {@code @Transactional}，确保越权拒绝的独立审计事务（{@code REQUIRES_NEW}）不会在小容量连接池下产生嵌套锁。</p>
 * <p>兼管教师可见范围同时限定三个维度：本人操作（{@code actor_user_id = currentUserId}）、
 * 目标为未删除非管理员普通师生（兼容 {@code USER_IMPORTED} 空目标批次汇总）、事件类型属于 7 项白名单。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SystemAuditServiceImpl implements ISystemAuditService {

    /**
     * 兼任管理员的教师允许可见的安全审计事件类型白名单（严格 7 项账号管理事件，对齐 Q1 方案 A）。
     */
    public static final List<String> DUAL_ROLE_TEACHER_ALLOWED_EVENT_TYPES = List.of(
            AuditEventType.USER_CREATED.name(),
            AuditEventType.USER_IMPORTED.name(),
            AuditEventType.USER_UPDATED.name(),
            AuditEventType.USERNAME_CHANGED.name(),
            AuditEventType.USER_ENABLED.name(),
            AuditEventType.USER_DISABLED.name(),
            AuditEventType.PASSWORD_RESET.name()
    );

    private static final String RESULT_SUCCESS = "SUCCESS";
    private static final String RESULT_FAILURE = "FAILURE";

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final SysAuditMapper sysAuditMapper;
    private final ManagementScopeGuard managementScopeGuard;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;

    @Override
    public PageResult<AuditLogSummaryVO> pageAuditLogs(LoginUser actor,
                                                       AuditLogPageQueryBO query,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        ManagementScope scope = managementScopeGuard.requireAnyScope(actor, meta, requestPath);
        if (query == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "查询参数不能为空");
        }
        AuditLogPageFilter filter = buildFilter(query);
        List<String> allowedEventTypes = scope == ManagementScope.NON_ADMIN_USERS
                ? DUAL_ROLE_TEACHER_ALLOWED_EVENT_TYPES
                : List.of();
        try {
            long total = sysAuditMapper.countManagedAuditLogs(filter, scope.name(), actor.getUserId(), allowedEventTypes);
            if (total == 0L) {
                return PageResult.empty();
            }
            int pageNo = query.getPageNo();
            int pageSize = query.getPageSize();
            long offset = (long) (pageNo - 1) * pageSize;

            List<AuditLogQueryRow> rows = sysAuditMapper.selectManagedAuditLogPage(
                    filter, scope.name(), actor.getUserId(), allowedEventTypes, offset, pageSize);
            if (rows == null || rows.isEmpty()) {
                return PageResult.empty(total);
            }
            List<AuditLogSummaryVO> list = new ArrayList<>(rows.size());
            for (AuditLogQueryRow row : rows) {
                list.add(toSummaryVO(row));
            }
            return new PageResult<>(list, total);
        } catch (DataAccessException ex) {
            log.warn("[audit][postgres unavailable during pageAuditLogs err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public AuditLogDetailVO getAuditLogDetail(LoginUser actor,
                                              Long id,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        ManagementScope scope = managementScopeGuard.requireAnyScope(actor, meta, requestPath);
        if (id == null || id <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "审计记录 ID 不合法");
        }
        List<String> allowedEventTypes = scope == ManagementScope.NON_ADMIN_USERS
                ? DUAL_ROLE_TEACHER_ALLOWED_EVENT_TYPES
                : List.of();
        AuditLogQueryRow row;
        try {
            row = sysAuditMapper.selectManagedAuditLogById(id, scope.name(), actor.getUserId(), allowedEventTypes);
        } catch (DataAccessException ex) {
            log.warn("[audit][postgres unavailable during getAuditLogDetail err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }

        if (row == null) {
            if (scope == ManagementScope.ALL) {
                throw new ServiceException(GlobalErrorCodeConstants.NOT_FOUND, "审计记录不存在");
            }
            // 防存在性探测（Q3）：兼管教师查询越权或不存在的 ID 统一返回 403 且不泄露 targetUserId
            throw managementScopeGuard.scopeDenied(actor, null, meta, requestPath, null);
        }
        return toDetailVO(row);
    }

    private AuditLogPageFilter buildFilter(AuditLogPageQueryBO query) {
        Long actorUserId = query.getActorUserId();
        if (actorUserId != null && actorUserId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "操作者用户 ID 不合法");
        }
        Long targetUserId = query.getTargetUserId();
        if (targetUserId != null && targetUserId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "目标用户 ID 不合法");
        }
        String eventType = validateEventType(query.getEventType());
        String result = validateResult(query.getResult());
        LocalDateTime occurredFromUtc = parseUtcDateTime(query.getOccurredFrom());
        LocalDateTime occurredToUtc = parseUtcDateTime(query.getOccurredTo());
        if (occurredFromUtc != null && occurredToUtc != null && occurredFromUtc.isAfter(occurredToUtc)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "发生开始时间不能晚于结束时间");
        }
        return new AuditLogPageFilter(
                actorUserId,
                toContainsLikePattern(query.getActorKeyword()),
                targetUserId,
                toContainsLikePattern(query.getTargetKeyword()),
                eventType,
                result,
                occurredFromUtc,
                occurredToUtc
        );
    }

    private static String validateEventType(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return AuditEventType.valueOf(trimmed).name();
        } catch (IllegalArgumentException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "不支持的审计事件类型");
        }
    }

    private static String validateResult(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        if (RESULT_SUCCESS.equals(trimmed) || RESULT_FAILURE.equals(trimmed)) {
            return trimmed;
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "不支持的事件结果筛选值");
    }

    private static LocalDateTime parseUtcDateTime(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return OffsetDateTime.parse(trimmed)
                    .withOffsetSameInstant(ZoneOffset.UTC)
                    .toLocalDateTime()
                    .truncatedTo(ChronoUnit.MICROS);
        } catch (DateTimeParseException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "时间筛选格式不正确，须为 ISO-8601 UTC 时间");
        }
    }

    private AuditLogSummaryVO toSummaryVO(AuditLogQueryRow row) {
        return AuditLogSummaryVO.builder()
                .id(toIdString(row.getId()))
                .eventId(row.getEventId())
                .eventType(row.getEventType())
                .actorUserId(toIdString(row.getActorUserId()))
                .actorUsername(row.getActorUsername())
                .actorRealName(row.getActorRealName())
                .actorUserType(row.getActorUserType())
                .targetUserId(toIdString(row.getTargetUserId()))
                .targetUsername(row.getTargetUsername())
                .targetRealName(row.getTargetRealName())
                .targetUserType(row.getTargetUserType())
                .sessionId(toIdString(row.getSessionId()))
                .clientType(row.getClientType())
                .maskedIp(SessionDisplaySanitizer.maskIp(row.getIpAddress()))
                .result(row.getResult())
                .reasonCode(row.getReasonCode())
                .occurredAt(UtcTimeUtils.formatUtc(row.getOccurredAt()))
                .build();
    }

    private AuditLogDetailVO toDetailVO(AuditLogQueryRow row) {
        return AuditLogDetailVO.builder()
                .id(toIdString(row.getId()))
                .eventId(row.getEventId())
                .eventType(row.getEventType())
                .actorUserId(toIdString(row.getActorUserId()))
                .actorUsername(row.getActorUsername())
                .actorRealName(row.getActorRealName())
                .actorUserType(row.getActorUserType())
                .targetUserId(toIdString(row.getTargetUserId()))
                .targetUsername(row.getTargetUsername())
                .targetRealName(row.getTargetRealName())
                .targetUserType(row.getTargetUserType())
                .sessionId(toIdString(row.getSessionId()))
                .clientType(row.getClientType())
                .maskedIp(SessionDisplaySanitizer.maskIp(row.getIpAddress()))
                .result(row.getResult())
                .reasonCode(row.getReasonCode())
                .occurredAt(UtcTimeUtils.formatUtc(row.getOccurredAt()))
                .detail(parseAndSanitizeDetail(row.getDetailJson()))
                .build();
    }

    private Map<String, Object> parseAndSanitizeDetail(String detailJson) {
        if (detailJson == null || detailJson.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> parsed = objectMapper.readValue(detailJson, MAP_TYPE);
            return auditLogService.sanitizeDetail(parsed);
        } catch (Exception ex) {
            log.warn("[audit][failed to parse audit detail json err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR, "审计详情数据解析失败");
        }
    }

    private static String toIdString(Long id) {
        return id == null ? null : String.valueOf(id);
    }

    private static String toContainsLikePattern(String raw) {
        String trimmed = trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String escaped = trimmed
                .replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
        return "%" + escaped + "%";
    }

    private static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
