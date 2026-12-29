package cn.learnloop.system.ai.qa.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AiGovernanceErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.qa.domain.bo.CourseQaQualityQueryBO;
import cn.learnloop.system.ai.qa.domain.vo.CourseQaQualityVO;
import cn.learnloop.system.ai.qa.domain.vo.QaQualityAggregateRow;
import cn.learnloop.system.ai.qa.domain.vo.QaReasonAggregateRow;
import cn.learnloop.system.ai.qa.mapper.QaQualityMapper;
import cn.learnloop.system.ai.qa.support.QaQualityCalculator;
import cn.learnloop.system.ai.qa.support.QaQuotaRules;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 教师课程问答质量匿名汇总服务（M3-E09，对齐 ADR-0019）。
 * 独立于 M2 学情快照，不读写快照表，不返回任何个人身份、个人次数、问答正文或自由文本反馈。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseQaQualityServiceImpl implements ICourseQaQualityService {

    private static final int MAX_CUSTOM_DAYS = 366;
    private static final String PRESET_LAST_7 = "LAST_7_DAYS";
    private static final String PRESET_LAST_30 = "LAST_30_DAYS";
    private static final String PRESET_SEMESTER = "SEMESTER";
    private static final String PRESET_CUSTOM = "CUSTOM";

    private final CourseAccessService courseAccessService;
    private final SysPermissionMapper permissionMapper;
    private final QaQualityMapper qualityMapper;
    private final Clock clock;

    private record DateWindow(String preset, LocalDate fromDate, LocalDate toDate) {
    }

    @Override
    public CourseQaQualityVO getCourseQuality(LoginUser actor,
                                              Long courseId,
                                              CourseQaQualityQueryBO query,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "VIEW_COURSE_QA_QUALITY");
        CourseAccessContext context = courseAccessService.requireAccess(
                actor, courseId, requirement, meta, requestPath);
        try {
            List<String> perms = permissionMapper.selectPermissionCodesByUserId(actor.getUserId());
            if (perms == null || !perms.contains("course:qa:quality")) {
                courseAccessService.recordAccessDenied(
                        actor, courseId, context.course().getCourseNo(),
                        "VIEW_COURSE_QA_QUALITY", CourseAccessService.REASON_PERMISSION_REVOKED,
                        meta, requestPath, null);
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            }
            DateWindow window = resolveWindow(query, context.course());
            LocalDateTime fromUtc = window.fromDate().atStartOfDay().minusHours(8);
            LocalDateTime toUtcExclusive = window.toDate().plusDays(1).atStartOfDay().minusHours(8);
            QaQualityAggregateRow row = qualityMapper.aggregateStudentQuality(courseId, fromUtc, toUtcExclusive);
            if (row == null) {
                row = new QaQualityAggregateRow();
            }
            Map<String, Long> reasonMap = new LinkedHashMap<>();
            if (row.getFeedbackCount() > 0 && row.getFeedbackStudentCount() >= QaQualityCalculator.PRIVACY_MIN_STUDENTS) {
                List<QaReasonAggregateRow> reasons = qualityMapper.aggregateUnhelpfulReasons(
                        courseId, fromUtc, toUtcExclusive);
                if (reasons != null) {
                    for (QaReasonAggregateRow item : reasons) {
                        if (item != null && item.getReasonCode() != null) {
                            reasonMap.put(item.getReasonCode(), item.getCount());
                        }
                    }
                }
            }
            return QaQualityCalculator.build(
                    window.preset(),
                    window.fromDate().toString(),
                    window.toDate().toString(),
                    row.getParticipatingStudentCount(),
                    row.getEffectiveTurnCount(),
                    row.getAnsweredCount(),
                    row.getPartiallyAnsweredCount(),
                    row.getRefusalCount(),
                    row.getFeedbackStudentCount(),
                    row.getFeedbackCount(),
                    row.getHelpfulCount(),
                    row.getUnhelpfulCount(),
                    reasonMap);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[qa][quality aggregate db error courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private DateWindow resolveWindow(CourseQaQualityQueryBO query, Course course) {
        LocalDate today = LocalDateTime.now(clock.withZone(ZoneOffset.UTC))
                .plusHours(QaQuotaRules.BEIJING_OFFSET.getTotalSeconds() / 3600)
                .toLocalDate();
        String rawPreset = query == null || query.getPreset() == null || query.getPreset().isBlank()
                ? PRESET_LAST_7
                : query.getPreset().strip().toUpperCase(Locale.ROOT);
        return switch (rawPreset) {
            case PRESET_LAST_7 -> new DateWindow(PRESET_LAST_7, today.minusDays(6), today);
            case PRESET_LAST_30 -> new DateWindow(PRESET_LAST_30, today.minusDays(29), today);
            case PRESET_SEMESTER -> {
                LocalDate start = course.getStartDate() != null ? course.getStartDate() : today.minusDays(179);
                LocalDate end = course.getEndDate() != null && course.getEndDate().isBefore(today)
                        ? course.getEndDate()
                        : today;
                if (end.isBefore(start)) {
                    end = start;
                }
                yield new DateWindow(PRESET_SEMESTER, start, end);
            }
            case PRESET_CUSTOM -> {
                LocalDate from = parseDate(query == null ? null : query.getFromDate());
                LocalDate to = parseDate(query == null ? null : query.getToDate());
                if (from == null || to == null || to.isBefore(from)) {
                    throw new ServiceException(AiGovernanceErrorCodeConstants.QA_QUALITY_RANGE_INVALID);
                }
                long span = ChronoUnit.DAYS.between(from, to) + 1;
                if (span > MAX_CUSTOM_DAYS) {
                    throw new ServiceException(AiGovernanceErrorCodeConstants.QA_QUALITY_RANGE_INVALID,
                            "自定义统计区间不能超过 366 天");
                }
                yield new DateWindow(PRESET_CUSTOM, from, to);
            }
            default -> throw new ServiceException(AiGovernanceErrorCodeConstants.QA_QUALITY_RANGE_INVALID,
                    "统计范围仅支持 LAST_7_DAYS、LAST_30_DAYS、SEMESTER 或 CUSTOM");
        };
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(raw.strip());
        } catch (DateTimeParseException ex) {
            return null;
        }
    }
}
