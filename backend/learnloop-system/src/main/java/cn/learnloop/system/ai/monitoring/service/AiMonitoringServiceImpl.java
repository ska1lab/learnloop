package cn.learnloop.system.ai.monitoring.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AiGovernanceErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.IndexErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.domain.entity.AiIdempotencyRecord;
import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.entity.AiRuntimeControl;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.indexing.config.IndexingProperties;
import cn.learnloop.system.ai.indexing.domain.entity.IndexJob;
import cn.learnloop.system.ai.indexing.domain.entity.RagCourseIndexState;
import cn.learnloop.system.ai.indexing.domain.entity.RagCourseRebuildTarget;
import cn.learnloop.system.ai.indexing.domain.enums.IndexCourseState;
import cn.learnloop.system.ai.indexing.domain.enums.IndexRebuildTargetState;
import cn.learnloop.system.ai.indexing.mapper.IndexJobMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import cn.learnloop.system.ai.mapper.AiIdempotencyRecordMapper;
import cn.learnloop.system.ai.mapper.AiModelConfigVersionMapper;
import cn.learnloop.system.ai.mapper.AiRuntimeControlMapper;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialIndexStatus;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.domain.enums.RagIndexJobKind;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.service.MaterialRules;
import cn.learnloop.system.ai.monitoring.domain.vo.AiActiveModelVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiAdminRebuildResultVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiConfigChangeVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiCourseRebuildOverviewVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiFailureCountVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiIndexQueueStatsVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiPurposeStatsVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiRecentFailureVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiRuntimeAlertVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiRuntimeOverviewVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiTokenUsageVO;
import cn.learnloop.system.ai.monitoring.mapper.AiMonitoringMapper;
import cn.learnloop.system.ai.qa.support.QaQuotaRules;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.user.ManagementScopeGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 独立管理员 AI 运行概览与维护性重建服务（M3-E09，对齐 ADR-0008 / ADR-0019）。
 * 严禁返回任何课程资料名称、正文、学生身份或个人问答内容。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AiMonitoringServiceImpl implements IAiMonitoringService {

    private static final String IDEMPOTENCY_OPERATION = "AI_ADMIN_COURSE_REBUILD";
    private static final String TIMEZONE_LABEL = "Asia/Shanghai";
    private static final int RECENT_LIMIT = 20;
    private static final int REBUILD_COURSES_LIMIT = 50;
    private static final Set<CourseStatus> REBUILD_ALLOWED_STATUSES =
            Set.of(CourseStatus.PREPARING, CourseStatus.ONGOING, CourseStatus.ARCHIVED);

    private final ManagementScopeGuard managementScopeGuard;
    private final AiRuntimeControlMapper runtimeControlMapper;
    private final AiMonitoringMapper monitoringMapper;
    private final AiIdempotencyRecordMapper idempotencyMapper;
    private final AiModelConfigVersionMapper aiVersionMapper;
    private final CourseMapper courseMapper;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final IndexJobMapper jobMapper;
    private final IndexStateMapper stateMapper;
    private final IndexingProperties indexingProperties;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public AiRuntimeOverviewVO getRuntimeOverview(LoginUser actor,
                                                  HttpRequestMeta meta,
                                                  String requestPath) {
        managementScopeGuard.requireIndependentAdminScope(actor, null, meta, requestPath);
        try {
            LocalDateTime nowUtc = nowUtc();
            LocalDateTime dayStartUtc = QaQuotaRules.beijingDayStartUtc(nowUtc);
            LocalDateTime dayEndUtc = dayStartUtc.plusDays(1);
            LocalDate beijingDate = nowUtc.plusHours(8).toLocalDate();

            AiRuntimeControl control = runtimeControlMapper.selectControl();
            if (control == null) {
                log.error("[ai-monitoring][overview missing ai_runtime_control singleton]");
                throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "运行控制状态缺失，服务暂不可用");
            }
            boolean globalDisabled = Boolean.TRUE.equals(control.getGlobalDisabled());
            AiActiveModelVO activeChat = monitoringMapper.selectActiveModel(AiModelType.CHAT.name());
            AiActiveModelVO activeEmbedding = monitoringMapper.selectActiveModel(AiModelType.EMBEDDING.name());
            AiPurposeStatsVO summary = monitoringMapper.selectDailySummary(dayStartUtc, dayEndUtc);
            AiTokenUsageVO tokenUsage = monitoringMapper.selectDailyTokenUsage(dayStartUtc, dayEndUtc);
            List<AiPurposeStatsVO> purposeRows = monitoringMapper.selectDailyPurposeStats(dayStartUtc, dayEndUtc);
            List<AiFailureCountVO> failureCounts = monitoringMapper.selectDailyFailureCounts(dayStartUtc, dayEndUtc);
            AiIndexQueueStatsVO indexQueue = monitoringMapper.selectIndexQueueStats(dayStartUtc, dayEndUtc);
            long rebuildCourseTotalCount = monitoringMapper.countRebuildCourses();
            List<AiCourseRebuildOverviewVO> rebuildCourses = monitoringMapper.selectRebuildCourses(REBUILD_COURSES_LIMIT);
            List<AiRecentFailureVO> recentFailures = monitoringMapper.selectRecentFailures(RECENT_LIMIT);
            List<AiConfigChangeVO> configChanges = monitoringMapper.selectRecentConfigChanges(RECENT_LIMIT);

            AiRuntimeOverviewVO vo = new AiRuntimeOverviewVO();
            vo.setDate(beijingDate.toString());
            vo.setTimezone(TIMEZONE_LABEL);
            vo.setGlobalDisabled(globalDisabled);
            vo.setGlobalDisabledAt(UtcTimeUtils.formatUtc(control.getDisabledAt()));
            vo.setGlobalVersion(control.getVersion());
            vo.setActiveChatModel(activeChat);
            vo.setActiveEmbeddingModel(activeEmbedding);

            if (summary != null) {
                vo.setTodayTotalCalls(summary.getTotalCalls());
                vo.setTodaySuccessCalls(summary.getSuccessCalls());
                vo.setTodayFailureCalls(summary.getFailureCalls());
                vo.setTodayTotalRetries(summary.getTotalRetries());
                vo.setTodayAvgDurationMs(summary.getAvgDurationMs());
                vo.setTodayP95DurationMs(summary.getP95DurationMs());
            }
            if (tokenUsage == null) {
                tokenUsage = new AiTokenUsageVO();
            }
            vo.setTokenUsage(tokenUsage);
            vo.setPurposeStats(mergeAllPurposes(purposeRows));
            vo.setFailureCounts(failureCounts == null ? List.of() : failureCounts);
            vo.setIndexQueue(indexQueue == null ? new AiIndexQueueStatsVO() : indexQueue);
            List<AiCourseRebuildOverviewVO> safeRebuildCourses = rebuildCourses == null ? List.of() : rebuildCourses;
            vo.setRebuildCourseTotalCount(Math.max(rebuildCourseTotalCount, safeRebuildCourses.size()));
            vo.setRebuildCoursesTruncated(vo.getRebuildCourseTotalCount() > safeRebuildCourses.size());
            vo.setRebuildCourses(safeRebuildCourses);
            vo.setRecentFailures(recentFailures == null ? List.of() : recentFailures);
            vo.setRecentConfigChanges(configChanges == null ? List.of() : configChanges);
            vo.setAlerts(buildAlerts(globalDisabled, activeChat, activeEmbedding, vo.getTodayFailureCalls(),
                    vo.getIndexQueue(), vo.getRebuildCourseTotalCount(), vo.isRebuildCoursesTruncated()));
            return vo;
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[ai-monitoring][overview db error err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public AiAdminRebuildResultVO triggerCourseRebuild(LoginUser actor,
                                                       Long courseId,
                                                       String idempotencyKey,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        managementScopeGuard.requireIndependentAdminScope(actor, null, meta, requestPath);
        if (courseId == null || courseId <= 0) {
            throw new ServiceException(AiGovernanceErrorCodeConstants.AI_MONITORING_COURSE_NOT_FOUND);
        }
        if (!CourseRules.isValidIdempotencyKey(idempotencyKey)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "缺少或非法的 Idempotency-Key");
        }
        String scopeKey = String.valueOf(courseId);
        String requestHash = MaterialRules.sha256Hex(IDEMPOTENCY_OPERATION + "\u001F" + courseId);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> rebuildCourseInTx(
                    actor, courseId, scopeKey, idempotencyKey, requestHash, meta));
        } catch (DuplicateKeyException ex) {
            AiIdempotencyRecord existing = idempotencyMapper.selectByKey(
                    actor.getUserId(), IDEMPOTENCY_OPERATION, scopeKey, idempotencyKey);
            if (existing == null || !Objects.equals(existing.getRequestHash(), requestHash)) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_IDEMPOTENCY_CONFLICT);
            }
            if (!"COMPLETED".equals(existing.getState())) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_IDEMPOTENCY_IN_PROGRESS);
            }
            if (existing.getExpiresAt() == null || !existing.getExpiresAt().isAfter(nowUtc())) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_IDEMPOTENCY_CONFLICT);
            }
            return readStoredResult(existing.getResponseJson());
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[ai-monitoring][admin rebuild db error courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private AiAdminRebuildResultVO rebuildCourseInTx(LoginUser actor,
                                                     Long courseId,
                                                     String scopeKey,
                                                     String idempotencyKey,
                                                     String requestHash,
                                                     HttpRequestMeta meta) {
        LocalDateTime now = nowUtc();
        AiIdempotencyRecord existing = idempotencyMapper.selectByKey(
                actor.getUserId(), IDEMPOTENCY_OPERATION, scopeKey, idempotencyKey);
        Long recordId;
        if (existing != null) {
            if (!Objects.equals(existing.getRequestHash(), requestHash)) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_IDEMPOTENCY_CONFLICT);
            }
            if ("COMPLETED".equals(existing.getState())) {
                if (existing.getExpiresAt() != null && existing.getExpiresAt().isAfter(now)) {
                    return readStoredResult(existing.getResponseJson());
                }
                int reclaimed = idempotencyMapper.reclaimExpired(
                        existing.getId(), requestHash, now, now.plusHours(24));
                if (reclaimed != 1) {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_IDEMPOTENCY_IN_PROGRESS);
                }
                recordId = existing.getId();
            } else {
                if (existing.getExpiresAt() != null && !existing.getExpiresAt().isAfter(now)) {
                    int reclaimed = idempotencyMapper.reclaimStaleInProgress(
                            existing.getId(), requestHash, now, now.plusHours(24));
                    if (reclaimed != 1) {
                        throw new ServiceException(IndexErrorCodeConstants.INDEX_IDEMPOTENCY_IN_PROGRESS);
                    }
                    recordId = existing.getId();
                } else {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_IDEMPOTENCY_IN_PROGRESS);
                }
            }
        } else {
            AiIdempotencyRecord record = new AiIdempotencyRecord();
            record.setActorUserId(actor.getUserId());
            record.setOperation(IDEMPOTENCY_OPERATION);
            record.setScopeKey(scopeKey);
            record.setIdemKey(idempotencyKey);
            record.setRequestHash(requestHash);
            record.setCreatedAt(now);
            record.setUpdatedAt(now);
            record.setExpiresAt(now.plusHours(24));
            idempotencyMapper.insertRecord(record);
            recordId = record.getId();
        }

        Course course = courseMapper.selectActiveByIdForUpdate(courseId);
        if (course == null || Boolean.TRUE.equals(course.getDeleted())) {
            throw new ServiceException(AiGovernanceErrorCodeConstants.AI_MONITORING_COURSE_NOT_FOUND);
        }
        CourseStatus status = CourseStatus.fromCode(course.getStatus());
        if (status == null || !REBUILD_ALLOWED_STATUSES.contains(status)) {
            throw new ServiceException(AiGovernanceErrorCodeConstants.AI_MONITORING_COURSE_NOT_FOUND);
        }

        RagCourseIndexState stateRow = stateMapper.selectCourseState(courseId);
        boolean paused = stateRow != null && IndexCourseState.REBUILD_REQUIRED.name().equals(stateRow.getState());
        String actorKey = String.valueOf(actor.getUserId());
        int enqueuedCount = 0;
        String indexState = paused ? IndexCourseState.REBUILD_REQUIRED.name() : IndexCourseState.READY.name();

        if (paused) {
            if (stateRow.getRequiredSpaceId() == null) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_NOT_AVAILABLE);
            }
            Long requiredSpaceId = stateRow.getRequiredSpaceId();
            List<RagCourseRebuildTarget> targets = stateMapper.selectTargetsByCourseAndSpace(courseId, requiredSpaceId);
            boolean activeBlocked = false;
            if (targets != null) {
                for (RagCourseRebuildTarget target : targets) {
                    if (target == null
                            || (!IndexRebuildTargetState.PENDING.name().equals(target.getState())
                            && !IndexRebuildTargetState.FAILED.name().equals(target.getState()))) {
                        continue;
                    }
                    CourseMaterial material = materialMapper.selectByIdAny(target.getMaterialId());
                    if (material == null
                            || !courseId.equals(material.getCourseId())
                            || Boolean.TRUE.equals(material.getDeleted())
                            || material.getPurgedAt() != null
                            || !Objects.equals(material.getCurrentVersionId(), target.getVersionId())) {
                        continue;
                    }
                    CourseMaterialVersion version = versionMapper.selectInMaterial(
                            courseId, target.getMaterialId(), target.getVersionId());
                    if (version == null || !MaterialVersionState.CURRENT.name().equals(version.getState())) {
                        continue;
                    }
                    if (jobMapper.selectActiveByVersion(version.getId()) != null) {
                        activeBlocked = true;
                        continue;
                    }
                    insertRebuildJob(courseId, target.getMaterialId(), version.getId(), requiredSpaceId, actorKey, now);
                    stateMapper.upsertTargetPreservingResolved(
                            courseId, requiredSpaceId, target.getMaterialId(), version.getId(), actorKey, now);
                    versionMapper.resetIndexForRestore(version.getId(), actorKey, now);
                    enqueuedCount++;
                }
            }
            if (enqueuedCount == 0) {
                if (activeBlocked) {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
                }
                throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_NOT_AVAILABLE);
            }
        } else {
            AiModelConfigVersion activeEmbedding = aiVersionMapper.selectActiveByModelType(AiModelType.EMBEDDING.name());
            Long activeSpaceId = activeEmbedding == null ? null : activeEmbedding.getEmbeddingSpaceId();
            if (activeSpaceId == null) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_NOT_AVAILABLE);
            }
            List<CourseMaterialVersion> versions = stateMapper.selectCurrentVersionsForRebuild(courseId);
            boolean activeBlocked = false;
            if (versions != null) {
                for (CourseMaterialVersion version : versions) {
                    if (version == null || version.getId() == null) {
                        continue;
                    }
                    if (jobMapper.selectActiveByVersion(version.getId()) != null) {
                        activeBlocked = true;
                        continue;
                    }
                    insertRebuildJob(courseId, version.getMaterialId(), version.getId(), activeSpaceId, actorKey, now);
                    if (!MaterialIndexStatus.READY.name().equals(version.getIndexStatus())) {
                        versionMapper.resetIndexForRestore(version.getId(), actorKey, now);
                    }
                    enqueuedCount++;
                }
            }
            if (enqueuedCount == 0) {
                if (activeBlocked) {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
                }
                throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_NOT_AVAILABLE);
            }
        }

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(courseId));
        detail.put("courseNo", course.getCourseNo());
        detail.put("action", "ADMIN_MAINTENANCE_REBUILD");
        detail.put("resourceType", "RAG_INDEX");
        detail.put("scope", "COURSE:" + courseId);
        detail.put("jobKind", RagIndexJobKind.REBUILD.name());
        detail.put("enqueuedCount", enqueuedCount);
        auditLogService.recordInCurrentTx(
                AuditEventType.AI_MAINTENANCE_REBUILD_REQUESTED,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail);

        AiAdminRebuildResultVO result = new AiAdminRebuildResultVO(String.valueOf(courseId), indexState, enqueuedCount);
        try {
            String json = objectMapper.writeValueAsString(result);
            idempotencyMapper.complete(recordId, 0, json, nowUtc());
        } catch (Exception ex) {
            throw new ServiceException(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR);
        }
        return result;
    }

    private void insertRebuildJob(Long courseId,
                                  Long materialId,
                                  Long versionId,
                                  Long vectorSpaceId,
                                  String actorKey,
                                  LocalDateTime now) {
        IndexJob job = new IndexJob();
        job.setCourseId(courseId);
        job.setMaterialId(materialId);
        job.setVersionId(versionId);
        job.setJobKind(RagIndexJobKind.REBUILD.name());
        job.setStatus("PENDING");
        job.setRetryCount(0);
        job.setMaxRetries(indexingProperties.getMaxTaskRetries());
        job.setTotalChunks(0);
        job.setCompletedChunks(0);
        job.setVectorSpaceId(vectorSpaceId);
        job.setVersion(1);
        job.setCreator(actorKey);
        job.setCreateTime(now);
        job.setUpdater(actorKey);
        job.setUpdateTime(now);
        jobMapper.insertJob(job);
    }

    private List<AiPurposeStatsVO> mergeAllPurposes(List<AiPurposeStatsVO> rows) {
        Map<String, AiPurposeStatsVO> byPurpose = new LinkedHashMap<>();
        if (rows != null) {
            for (AiPurposeStatsVO row : rows) {
                if (row != null && row.getPurpose() != null) {
                    byPurpose.put(row.getPurpose(), row);
                }
            }
        }
        List<AiPurposeStatsVO> result = new ArrayList<>();
        for (AiCallPurpose purpose : AiCallPurpose.values()) {
            AiPurposeStatsVO existing = byPurpose.get(purpose.name());
            if (existing != null) {
                result.add(existing);
            } else {
                AiPurposeStatsVO empty = new AiPurposeStatsVO();
                empty.setPurpose(purpose.name());
                result.add(empty);
            }
        }
        return result;
    }

    private List<AiRuntimeAlertVO> buildAlerts(boolean globalDisabled,
                                               AiActiveModelVO activeChat,
                                               AiActiveModelVO activeEmbedding,
                                               long todayFailureCalls,
                                               AiIndexQueueStatsVO indexQueue,
                                               long rebuildCourseTotalCount,
                                               boolean rebuildCoursesTruncated) {
        List<AiRuntimeAlertVO> alerts = new ArrayList<>();
        if (globalDisabled) {
            alerts.add(new AiRuntimeAlertVO(
                    "CRITICAL",
                    "GLOBAL_DISABLED",
                    "平台 AI 能力当前处于全局紧急停用状态",
                    "排查故障原因并确认安全后，在「模型配置」页面执行全局恢复。"));
        }
        if (activeChat == null) {
            alerts.add(new AiRuntimeAlertVO(
                    "WARNING",
                    "CHAT_MODEL_MISSING",
                    "尚未启用对话（Chat）模型",
                    "请在「模型配置」页面完成 Chat 模型草稿测试并确认启用。"));
        }
        if (activeEmbedding == null) {
            alerts.add(new AiRuntimeAlertVO(
                    "WARNING",
                    "EMBEDDING_MODEL_MISSING",
                    "尚未启用向量化（Embedding）模型",
                    "请在「模型配置」页面完成 Embedding 模型草稿测试并确认启用。"));
        }
        if (rebuildCourseTotalCount > 0) {
            String recommendation = rebuildCoursesTruncated
                    ? "当前列表仅展示前 " + REBUILD_COURSES_LIMIT + " 门课程；请处理完当前批次或按课程 ID 手动触发维护性重建，全部成功或排除后课程恢复问答。"
                    : "向量空间已切换，可由本页或课程教师触发重建；全部成功或排除后课程恢复问答。";
            alerts.add(new AiRuntimeAlertVO(
                    "WARNING",
                    "COURSES_REBUILD_REQUIRED",
                    "当前有 " + rebuildCourseTotalCount + " 门课程待重建索引",
                    recommendation));
        }
        if (indexQueue != null && indexQueue.getFailedCount() > 0) {
            alerts.add(new AiRuntimeAlertVO(
                    "WARNING",
                    "INDEX_JOBS_FAILED",
                    "当前存在 " + indexQueue.getFailedCount() + " 条失败的索引任务",
                    "请检查失败分类与模型连通性，必要时通知课程教师在资料页重试或排除。"));
        }
        if (todayFailureCalls > 0) {
            alerts.add(new AiRuntimeAlertVO(
                    "INFO",
                    "TODAY_CALL_FAILURES",
                    "今日共发生 " + todayFailureCalls + " 次模型调用失败",
                    "请结合失败分类与近期脱敏异常排查凭据、网络或供应商状态。"));
        }
        return alerts;
    }

    private AiAdminRebuildResultVO readStoredResult(String json) {
        try {
            AiAdminRebuildResultVO vo = objectMapper.readValue(json, AiAdminRebuildResultVO.class);
            if (vo == null) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_VERSION_CONFLICT);
            }
            return vo;
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_VERSION_CONFLICT);
        }
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
