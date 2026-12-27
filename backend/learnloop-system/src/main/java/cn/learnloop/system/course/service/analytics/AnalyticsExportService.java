package cn.learnloop.system.course.service.analytics;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.analytics.AnalyticsDataset;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsExportBO;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 教师二次确认后的学情四表受控导出服务（M2.4 T11 / Issue #81 P1）。
 * <p>顺序固定：严格校验请求体 → 当前教师资格与成员复核 → 只读 REPEATABLE READ 事务解析
 * 统一数据集（归档默认快照、实时默认 LIVE/显式本课旧批次）→ 事务结束后内存生成工作簿 →
 * 独立 {@code REQUIRES_NEW} 事务严格写入 {@code COURSE_ANALYTICS_EXPORTED} 审计并提交 →
 * 返回字节交由控制器设置 XLSX 响应头。任何一步失败都不返回文件或 XLSX 头。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AnalyticsExportService {

    public static final String ACTION_EXPORT = "EXPORT_COURSE_ANALYTICS";
    public static final String AUDIT_SCOPE = "OVERVIEW,STUDENT_PROGRESS,TASK_ANALYSIS,KNOWLEDGE_POINTS";

    private static final Pattern POSITIVE_LONG = Pattern.compile("^[1-9][0-9]*$");

    private final CourseMapper courseMapper;
    private final AnalyticsDatasetResolver datasetResolver;
    private final CourseAccessService courseAccessService;
    private final PlatformTransactionManager transactionManager;
    private final AnalyticsExportWorkbookGenerator workbookGenerator;
    private final AuditLogService auditLogService;
    private final Clock clock;

    public AnalyticsExportResult export(LoginUser actor,
                                        Long courseId,
                                        CourseAnalyticsExportBO body,
                                        HttpRequestMeta meta,
                                        String requestPath) {
        Long requestedSnapshotId = validateRequest(body);

        courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, ACTION_EXPORT),
                meta,
                requestPath
        );

        LocalDateTime now = nowUtcMicros();
        TransactionTemplate readTx = new TransactionTemplate(transactionManager);
        readTx.setReadOnly(true);
        readTx.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
        PreparedExport prepared;
        try {
            prepared = readTx.execute(status -> {
                Course course = datasetResolver.requireReadableCourse(courseMapper.selectActiveById(courseId));
                AnalyticsDataset dataset = datasetResolver.resolveDataset(
                        course,
                        requestedSnapshotId,
                        now,
                        actor,
                        ACTION_EXPORT,
                        AnalyticsDatasetResolver.RESOURCE_SNAPSHOT,
                        meta,
                        requestPath
                );
                return new PreparedExport(courseId, course.getCourseNo(), dataset);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[course-analytics-export][read db error courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (prepared == null) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }

        AnalyticsDataset dataset = prepared.dataset();
        AnalyticsExportWorkbook.GeneratedWorkbook workbook;
        try {
            workbook = workbookGenerator.generate(courseId, dataset);
        } catch (Exception ex) {
            log.error("[course-analytics-export][generate failed courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR, "生成导出文件失败，未导出文件");
        }

        Long snapshotId = dataset.getSnapshotId();
        String fileName = "course-analytics-" + courseId + "-"
                + (snapshotId == null ? "live" : "snapshot-" + snapshotId) + ".xlsx";
        try {
            auditLogService.recordIndependentStrict(
                    AuditEventType.COURSE_ANALYTICS_EXPORTED,
                    actor != null ? actor.getUserId() : null,
                    null,
                    actor != null ? actor.getSessionId() : null,
                    actor != null ? actor.getClientType() : null,
                    meta != null ? meta.clientIp() : null,
                    true,
                    null,
                    auditDetail(prepared, dataset, workbook)
            );
        } catch (Exception ex) {
            log.error("[course-analytics-export][audit failed courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "导出审计写入失败，未导出文件");
        }

        return new AnalyticsExportResult(
                workbook.bytes(),
                fileName,
                dataset.getSource(),
                snapshotId == null ? null : String.valueOf(snapshotId),
                dataset.getSequenceNo(),
                workbook.overviewRowCount(),
                workbook.studentRowCount(),
                workbook.taskRowCount(),
                workbook.knowledgeRowCount()
        );
    }

    private static Long validateRequest(CourseAnalyticsExportBO body) {
        if (body == null) {
            throw badRequest("请求体不能为空");
        }
        if (body.hasUnknownFields()) {
            throw badRequest("请求包含不支持的字段");
        }
        if (!(body.getConfirmed() instanceof Boolean confirmed) || !confirmed) {
            throw badRequest("必须明确确认导出（confirmed 须为 true）");
        }
        Object rawSnapshotId = body.getSnapshotId();
        if (rawSnapshotId == null) {
            return null;
        }
        if (!(rawSnapshotId instanceof String text) || !POSITIVE_LONG.matcher(text).matches()) {
            throw badRequest("snapshotId 必须为正整数字符串或 null");
        }
        try {
            return Long.parseLong(text);
        } catch (NumberFormatException ex) {
            throw badRequest("snapshotId 不合法");
        }
    }

    private static Map<String, Object> auditDetail(PreparedExport prepared,
                                                   AnalyticsDataset dataset,
                                                   AnalyticsExportWorkbook.GeneratedWorkbook workbook) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(prepared.courseId()));
        detail.put("courseNo", prepared.courseNo());
        detail.put("action", ACTION_EXPORT);
        detail.put("source", dataset.getSource());
        if (dataset.getSnapshotId() != null) {
            detail.put("snapshotId", String.valueOf(dataset.getSnapshotId()));
        }
        if (dataset.getSequenceNo() != null) {
            detail.put("sequenceNo", dataset.getSequenceNo());
        }
        detail.put("metricVersion", dataset.getMetricVersion());
        detail.put("scope", AUDIT_SCOPE);
        detail.put("overviewRowCount", workbook.overviewRowCount());
        detail.put("studentRowCount", workbook.studentRowCount());
        detail.put("taskRowCount", workbook.taskRowCount());
        detail.put("knowledgeRowCount", workbook.knowledgeRowCount());
        return detail;
    }

    private static ServiceException badRequest(String message) {
        return new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, message);
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    private record PreparedExport(Long courseId, String courseNo, AnalyticsDataset dataset) {
    }
}
