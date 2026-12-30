package cn.learnloop.system.agent.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.agent.config.AgentProperties;
import cn.learnloop.system.agent.domain.bo.CourseAgentSettingBO;
import cn.learnloop.system.agent.domain.entity.CourseAiSetting;
import cn.learnloop.system.agent.domain.vo.CourseAgentSettingVO;
import cn.learnloop.system.agent.mapper.CourseAiSettingMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 课程 AI 总开关（M4 MVP-05）：平台允许时默认开启，仅课程负责人可调整。
 */
@Service
@RequiredArgsConstructor
public class CourseAgentSettingServiceImpl implements ICourseAgentSettingService {

    private final AgentAccessGuard accessGuard;
    private final AgentProperties properties;
    private final CourseAiSettingMapper settingMapper;
    private final CourseAccessService courseAccessService;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public CourseAgentSettingVO get(LoginUser actor, Long courseId, HttpRequestMeta meta, String requestPath) {
        AgentPrincipal principal = accessGuard.requireTeacherReader(
                actor, courseId, List.of(AgentAccessGuard.PERMISSION_SETTING_MANAGE),
                "VIEW_COURSE_AI_SETTING", meta, requestPath);
        CourseAiSetting row = settingMapper.selectByCourseId(courseId);
        boolean stored = row == null || !Boolean.FALSE.equals(row.getAgentEnabled());
        boolean platformAllowed = properties.isEnabled();
        return new CourseAgentSettingVO(
                platformAllowed && stored,
                platformAllowed,
                principal.owner(),
                row == null ? 0 : row.getVersion(),
                row == null ? null : UtcTimeUtils.formatUtc(row.getUpdatedAt()));
    }

    @Override
    public CourseAgentSettingVO update(LoginUser actor, Long courseId, CourseAgentSettingBO body,
                                       HttpRequestMeta meta, String requestPath) {
        if (body == null || body.enabled() == null || body.version() == null || body.version() < 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请提供 enabled 与非负 version");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        CourseAgentSettingVO result;
        try {
            result = tx.execute(status -> updateInTx(actor, courseId, body, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        if (result == null) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        return result;
    }

    private CourseAgentSettingVO updateInTx(LoginUser actor,
                                            Long courseId,
                                            CourseAgentSettingBO body,
                                            HttpRequestMeta meta,
                                            String requestPath) {
        CourseAccessContext context = accessGuard.lockTeacherOwnerInTx(
                actor, courseId, "UPDATE_COURSE_AI_SETTING",
                AgentAccessGuard.PERMISSION_SETTING_MANAGE, meta, requestPath);
        CourseAiSetting current = settingMapper.selectByCourseId(courseId);
        int currentVersion = current == null ? 0 : current.getVersion();
        if (currentVersion != body.version()) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }
        LocalDateTime now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        int nextVersion;
        if (currentVersion == 0) {
            int inserted = settingMapper.insertIfAbsent(courseId, body.enabled(), actor.getUserId(), now);
            if (inserted != 1) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
            }
            nextVersion = 1;
        } else {
            int updated = settingMapper.update(courseId, body.enabled(), actor.getUserId(), now, currentVersion);
            if (updated != 1) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
            }
            nextVersion = currentVersion + 1;
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(courseId));
        detail.put("versionNo", nextVersion);
        detail.put("newStatus", body.enabled() ? "ENABLED" : "DISABLED");
        auditLogService.recordInCurrentTx(
                AuditEventType.COURSE_AI_SETTING_UPDATED,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta == null ? null : meta.clientIp(),
                true,
                "SUCCESS",
                detail);
        boolean platformAllowed = properties.isEnabled();
        return new CourseAgentSettingVO(
                platformAllowed && body.enabled(),
                platformAllowed,
                context.owner(),
                nextVersion,
                UtcTimeUtils.formatUtc(now));
    }
}
