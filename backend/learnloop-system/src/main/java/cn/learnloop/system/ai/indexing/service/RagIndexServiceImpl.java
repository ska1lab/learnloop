package cn.learnloop.system.ai.indexing.service;

import cn.learnloop.common.exception.ErrorCode;
import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.IndexErrorCodeConstants;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.domain.entity.AiIdempotencyRecord;
import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.indexing.config.IndexingProperties;
import cn.learnloop.system.ai.indexing.domain.bo.RebuildIndexBO;
import cn.learnloop.system.ai.indexing.domain.entity.IndexJob;
import cn.learnloop.system.ai.indexing.domain.entity.RagChunkSet;
import cn.learnloop.system.ai.indexing.domain.entity.RagCourseIndexState;
import cn.learnloop.system.ai.indexing.domain.entity.RagCourseRebuildTarget;
import cn.learnloop.system.ai.indexing.domain.enums.IndexCourseState;
import cn.learnloop.system.ai.indexing.domain.enums.IndexRebuildScope;
import cn.learnloop.system.ai.indexing.domain.enums.IndexRebuildTargetState;
import cn.learnloop.system.ai.indexing.domain.vo.IndexVersionRow;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexExcludeResultVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexJobActionVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexOverviewVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexPreviewVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexVersionProgressVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagRebuildResultVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagRebuildTargetVO;
import cn.learnloop.system.ai.indexing.mapper.IndexContentMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexJobMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import cn.learnloop.system.ai.indexing.support.IndexFailureMessages;
import cn.learnloop.system.ai.indexing.support.IndexPreviewCodec;
import cn.learnloop.system.ai.mapper.AiIdempotencyRecordMapper;
import cn.learnloop.system.ai.mapper.AiModelConfigVersionMapper;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialFile;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialFileFormat;
import cn.learnloop.system.ai.material.domain.enums.MaterialHiddenContentStatus;
import cn.learnloop.system.ai.material.domain.enums.MaterialIndexStatus;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.domain.enums.RagIndexJobKind;
import cn.learnloop.system.ai.material.domain.vo.MaterialUploadResultVO;
import cn.learnloop.system.ai.material.mapper.CourseMaterialFileMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.service.MaterialRules;
import cn.learnloop.system.ai.material.storage.MaterialFileStorage;
import cn.learnloop.system.ai.material.validation.PptxHiddenContentInspector;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.nio.file.Path;
import java.time.Clock;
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
 * 教师端索引管理服务：查询/预览脱敏、重建幂等与目标入队、失败任务重试、候选任务取消、
 * 失败目标排除恢复、历史版本恢复为新候选版本。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RagIndexServiceImpl implements IRagIndexService {

    private static final String RESOURCE_TYPE_INDEX = "RAG_INDEX";
    private static final String RESOURCE_TYPE_JOB = "RAG_INDEX_JOB";
    private static final String RESOURCE_TYPE_TARGET = "RAG_REBUILD_TARGET";
    private static final String RESOURCE_TYPE_MATERIAL = "MATERIAL";

    private static final String IDEMPOTENCY_REBUILD = "RAG_INDEX_REBUILD";
    private static final String IDEMPOTENCY_RESTORE = "RAG_INDEX_RESTORE_VERSION";
    private static final String ACTIVE_STATE_COMPLETED = "COMPLETED";
    private static final Set<String> ACTIVE_JOB_STATUSES =
            Set.of("PENDING", "BLOCKED", "RUNNING", "RETRY_WAIT");
    private static final Set<CourseStatus> WRITABLE_COURSE_STATUSES =
            Set.of(CourseStatus.PREPARING, CourseStatus.ONGOING);
    private static final Set<CourseStatus> MAINTENANCE_COURSE_STATUSES =
            Set.of(CourseStatus.PREPARING, CourseStatus.ONGOING, CourseStatus.ARCHIVED);

    private final CourseAccessService courseAccessService;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final CourseMaterialFileMapper fileMapper;
    private final MaterialFileStorage fileStorage;
    private final PptxHiddenContentInspector hiddenContentInspector;
    private final IndexJobMapper jobMapper;
    private final IndexContentMapper contentMapper;
    private final IndexStateMapper stateMapper;
    private final AiIdempotencyRecordMapper idempotencyMapper;
    private final AiModelConfigVersionMapper aiVersionMapper;
    private final IndexPreviewCodec previewCodec;
    private final IndexingProperties indexingProperties;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    private record IdempotencyStart<T>(T replay, Long recordId) {
    }

    // =====================================================================================
    // 查询与预览
    // =====================================================================================

    @Override
    public RagIndexOverviewVO getOverview(LoginUser actor,
                                          Long courseId,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        CourseAccessRequirement requirement = teacherReadRequirement("VIEW_RAG_INDEX");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        try {
            RagCourseIndexState stateRow = stateMapper.selectCourseState(courseId);
            String state = resolveCourseState(stateRow);
            boolean paused = IndexCourseState.REBUILD_REQUIRED.name().equals(state);
            Long requiredSpaceId = paused && stateRow != null ? stateRow.getRequiredSpaceId() : null;

            List<RagCourseRebuildTarget> targetRows = requiredSpaceId == null
                    ? List.of()
                    : safeList(stateMapper.selectTargetsByCourseAndSpace(courseId, requiredSpaceId));
            int total = targetRows.size();
            int pending = 0;
            int ready = 0;
            int failed = 0;
            int excluded = 0;
            List<RagRebuildTargetVO> targets = new ArrayList<>(targetRows.size());
            for (RagCourseRebuildTarget target : targetRows) {
                String targetState = target.getState();
                if (IndexRebuildTargetState.PENDING.name().equals(targetState)) {
                    pending++;
                } else if (IndexRebuildTargetState.READY.name().equals(targetState)) {
                    ready++;
                } else if (IndexRebuildTargetState.FAILED.name().equals(targetState)) {
                    failed++;
                } else if (IndexRebuildTargetState.EXCLUDED.name().equals(targetState)) {
                    excluded++;
                }
                String failureCode = sanitizedFailureCode(target.getFailureCode());
                targets.add(new RagRebuildTargetVO(
                        str(target.getId()),
                        str(target.getMaterialId()),
                        str(target.getVersionId()),
                        targetState,
                        failureCode,
                        IndexFailureMessages.sanitizeReason(failureCode, null),
                        UtcTimeUtils.formatUtc(target.getExcludedAt()),
                        UtcTimeUtils.formatUtc(target.getCreateTime()),
                        UtcTimeUtils.formatUtc(target.getUpdateTime())
                ));
            }
            RagIndexOverviewVO.TargetCountsVO counts =
                    new RagIndexOverviewVO.TargetCountsVO(total, pending, ready, failed, excluded);

            List<IndexVersionRow> rows = safeList(jobMapper.selectOverviewRows(courseId));
            List<RagIndexVersionProgressVO> versions = new ArrayList<>(rows.size());
            for (IndexVersionRow row : rows) {
                versions.add(toVersionProgress(row));
            }
            return RagIndexOverviewVO.builder()
                    .state(state)
                    .requiredSpaceId(str(requiredSpaceId))
                    .requiredAt(paused && stateRow != null ? UtcTimeUtils.formatUtc(stateRow.getRequiredAt()) : null)
                    .resumedAt(stateRow == null ? null : UtcTimeUtils.formatUtc(stateRow.getResumedAt()))
                    .targetCounts(counts)
                    .targets(List.copyOf(targets))
                    .versions(List.copyOf(versions))
                    .build();
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[indexing][overview query failed courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public RagIndexPreviewVO getPreview(LoginUser actor,
                                        Long courseId,
                                        Long materialId,
                                        Long versionId,
                                        HttpRequestMeta meta,
                                        String requestPath) {
        CourseAccessRequirement requirement = teacherReadRequirement("VIEW_RAG_INDEX_PREVIEW");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        try {
            CourseMaterial material = materialId == null ? null : materialMapper.selectByIdAny(materialId);
            if (material == null || !courseId.equals(material.getCourseId())) {
                courseAccessService.verifyResourceBelongsToCourse(
                        courseId,
                        material != null ? material.getCourseId() : null,
                        actor,
                        RESOURCE_TYPE_MATERIAL,
                        "VIEW_RAG_INDEX_PREVIEW",
                        meta,
                        requestPath
                );
                throw new ServiceException(IndexErrorCodeConstants.INDEX_PREVIEW_NOT_AVAILABLE);
            }
            if (Boolean.TRUE.equals(material.getDeleted())
                    || material.getPurgedAt() != null
                    || versionId == null) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_PREVIEW_NOT_AVAILABLE);
            }
            CourseMaterialVersion version = versionMapper.selectInMaterial(courseId, materialId, versionId);
            if (version == null) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_PREVIEW_NOT_AVAILABLE);
            }
            RagChunkSet chunkSet = contentMapper.selectActiveChunkSetByVersion(courseId, materialId, versionId);
            if (chunkSet == null || chunkSet.getPreview() == null || chunkSet.getPreview().isBlank()) {
                chunkSet = contentMapper.selectLatestChunkSetByVersion(courseId, materialId, versionId);
            }
            if (chunkSet == null || chunkSet.getPreview() == null || chunkSet.getPreview().isBlank()) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_PREVIEW_NOT_AVAILABLE);
            }
            try {
                return previewCodec.toVO(chunkSet.getPreview(), String.valueOf(versionId));
            } catch (RuntimeException ex) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_PREVIEW_NOT_AVAILABLE);
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[indexing][preview query failed courseId={} materialId={} versionId={} err={}]",
                    courseId, materialId, versionId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    // =====================================================================================
    // 教师显式重建（幂等）
    // =====================================================================================

    @Override
    public RagRebuildResultVO rebuild(LoginUser actor,
                                      Long courseId,
                                      RebuildIndexBO bo,
                                      String idempotencyKey,
                                      HttpRequestMeta meta,
                                      String requestPath) {
        CourseAccessRequirement requirement = maintenanceRequirement("REBUILD_RAG_INDEX");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (!CourseRules.isValidIdempotencyKey(idempotencyKey)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "缺少或非法的 Idempotency-Key");
        }
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        IndexRebuildScope scope = IndexRebuildScope.fromCode(bo.getScope());
        if (scope == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "scope 仅支持 COURSE 或 MATERIAL");
        }
        Long materialId = null;
        if (scope == IndexRebuildScope.MATERIAL) {
            if (bo.getMaterialId() == null || bo.getMaterialId() <= 0) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                        "scope=MATERIAL 时必须提供有效的 materialId");
            }
            materialId = bo.getMaterialId();
        } else if (bo.getMaterialId() != null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                    "scope=COURSE 时不允许提供 materialId");
        }

        Long targetMaterialId = materialId;
        String scopeKey = String.valueOf(courseId);
        String requestHash = MaterialRules.sha256Hex(String.join("\u001F",
                IDEMPOTENCY_REBUILD,
                String.valueOf(courseId),
                scope.name(),
                targetMaterialId == null ? "" : String.valueOf(targetMaterialId)));
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> rebuildInTx(
                    actor, courseId, scope, targetMaterialId, requirement, idempotencyKey,
                    scopeKey, requestHash, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            return resolveDuplicateAfterRace(
                    actor, IDEMPOTENCY_REBUILD, scopeKey, idempotencyKey, requestHash,
                    RagRebuildResultVO.class,
                    IndexErrorCodeConstants.INDEX_IDEMPOTENCY_CONFLICT,
                    IndexErrorCodeConstants.INDEX_IDEMPOTENCY_IN_PROGRESS,
                    IndexErrorCodeConstants.INDEX_VERSION_CONFLICT,
                    IndexErrorCodeConstants.INDEX_VERSION_CONFLICT);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[indexing][rebuild failed courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private RagRebuildResultVO rebuildInTx(LoginUser actor,
                                           Long courseId,
                                           IndexRebuildScope scope,
                                           Long materialId,
                                           CourseAccessRequirement requirement,
                                           String idempotencyKey,
                                           String scopeKey,
                                           String requestHash,
                                           HttpRequestMeta meta,
                                           String requestPath) {
        courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:rag:rebuild", meta, requestPath);
        LocalDateTime now = nowUtc();
        IdempotencyStart<RagRebuildResultVO> idem = beginIdempotency(
                actor, IDEMPOTENCY_REBUILD, scopeKey, idempotencyKey, requestHash, now,
                RagRebuildResultVO.class,
                IndexErrorCodeConstants.INDEX_IDEMPOTENCY_CONFLICT,
                IndexErrorCodeConstants.INDEX_IDEMPOTENCY_IN_PROGRESS,
                IndexErrorCodeConstants.INDEX_VERSION_CONFLICT);
        if (idem.replay() != null) {
            return idem.replay();
        }

        Long actorId = actor.getUserId();
        String actorKey = String.valueOf(actorId);
        RagCourseIndexState stateRow = stateMapper.selectCourseState(courseId);
        boolean paused = stateRow != null
                && IndexCourseState.REBUILD_REQUIRED.name().equals(stateRow.getState());
        if (paused && stateRow.getRequiredSpaceId() == null) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_NOT_AVAILABLE);
        }
        String resultState = paused
                ? IndexCourseState.REBUILD_REQUIRED.name()
                : IndexCourseState.READY.name();

        List<String> jobIds = new ArrayList<>();
        Long auditVersionId = null;
        if (paused) {
            Long requiredSpaceId = stateRow.getRequiredSpaceId();
            if (scope == IndexRebuildScope.MATERIAL) {
                CourseMaterial material = lockOwnedMaterialForTargetInTx(
                        actor, courseId, materialId, "REBUILD_RAG_INDEX", meta, requestPath);
                if (Boolean.TRUE.equals(material.getDeleted())
                        || material.getPurgedAt() != null
                        || material.getCurrentVersionId() == null) {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_NOT_FOUND);
                }
                CourseMaterialVersion version = versionMapper.selectInMaterialForUpdate(
                        courseId, materialId, material.getCurrentVersionId());
                if (version == null || !MaterialVersionState.CURRENT.name().equals(version.getState())) {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_NOT_FOUND);
                }
                RagCourseRebuildTarget target = stateMapper.selectTargetByScope(
                        courseId, requiredSpaceId, version.getId());
                if (target == null) {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_NOT_FOUND);
                }
                if (!IndexRebuildTargetState.PENDING.name().equals(target.getState())
                        && !IndexRebuildTargetState.FAILED.name().equals(target.getState())) {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_STATE_CONFLICT);
                }
                if (jobMapper.selectActiveByVersion(version.getId()) != null) {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
                }
                IndexJob job = insertRebuildJob(
                        courseId, materialId, version.getId(), RagIndexJobKind.REBUILD,
                        requiredSpaceId, actorKey, now);
                stateMapper.upsertTargetPreservingResolved(
                        courseId, requiredSpaceId, materialId, version.getId(), actorKey, now);
                versionMapper.resetIndexForRestore(version.getId(), actorKey, now);
                jobIds.add(String.valueOf(job.getId()));
                auditVersionId = version.getId();
            } else {
                List<RagCourseRebuildTarget> targets = safeList(
                        stateMapper.selectTargetsByCourseAndSpace(courseId, requiredSpaceId));
                boolean eligible = false;
                boolean activeBlocked = false;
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
                    if (version == null
                            || !MaterialVersionState.CURRENT.name().equals(version.getState())) {
                        continue;
                    }
                    eligible = true;
                    if (jobMapper.selectActiveByVersion(version.getId()) != null) {
                        activeBlocked = true;
                        continue;
                    }
                    IndexJob job = insertRebuildJob(
                            courseId, target.getMaterialId(), version.getId(), RagIndexJobKind.REBUILD,
                            requiredSpaceId, actorKey, now);
                    stateMapper.upsertTargetPreservingResolved(
                            courseId, requiredSpaceId, target.getMaterialId(), version.getId(), actorKey, now);
                    versionMapper.resetIndexForRestore(version.getId(), actorKey, now);
                    jobIds.add(String.valueOf(job.getId()));
                    // 仅单一目标时记录版本号，便于审计检索。
                    auditVersionId = jobIds.size() == 1 ? version.getId() : null;
                }
                if (jobIds.isEmpty()) {
                    if (eligible && activeBlocked) {
                        throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
                    }
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_NOT_AVAILABLE);
                }
            }
        } else {
            Long activeSpaceId = currentActiveEmbeddingSpaceId();
            if (scope == IndexRebuildScope.MATERIAL) {
                CourseMaterial material = lockOwnedMaterialForTargetInTx(
                        actor, courseId, materialId, "REBUILD_RAG_INDEX", meta, requestPath);
                if (Boolean.TRUE.equals(material.getDeleted())
                        || material.getPurgedAt() != null
                        || material.getCurrentVersionId() == null) {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_NOT_AVAILABLE);
                }
                CourseMaterialVersion version = versionMapper.selectInMaterialForUpdate(
                        courseId, materialId, material.getCurrentVersionId());
                if (version == null || !MaterialVersionState.CURRENT.name().equals(version.getState())) {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_NOT_AVAILABLE);
                }
                if (jobMapper.selectActiveByVersion(version.getId()) != null) {
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
                }
                IndexJob job = insertRebuildJob(
                        courseId, materialId, version.getId(), RagIndexJobKind.REBUILD,
                        activeSpaceId, actorKey, now);
                if (!MaterialIndexStatus.READY.name().equals(version.getIndexStatus())) {
                    versionMapper.resetIndexForRestore(version.getId(), actorKey, now);
                }
                jobIds.add(String.valueOf(job.getId()));
                auditVersionId = version.getId();
            } else {
                List<CourseMaterialVersion> versions = safeList(
                        stateMapper.selectCurrentVersionsForRebuild(courseId));
                boolean activeBlocked = false;
                for (CourseMaterialVersion version : versions) {
                    if (version == null || version.getId() == null) {
                        continue;
                    }
                    if (jobMapper.selectActiveByVersion(version.getId()) != null) {
                        activeBlocked = true;
                        continue;
                    }
                    IndexJob job = insertRebuildJob(
                            courseId, version.getMaterialId(), version.getId(), RagIndexJobKind.REBUILD,
                            activeSpaceId, actorKey, now);
                    if (!MaterialIndexStatus.READY.name().equals(version.getIndexStatus())) {
                        versionMapper.resetIndexForRestore(version.getId(), actorKey, now);
                    }
                    jobIds.add(String.valueOf(job.getId()));
                }
                if (jobIds.isEmpty()) {
                    if (activeBlocked) {
                        throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
                    }
                    throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_NOT_AVAILABLE);
                }
            }
        }

        RagRebuildResultVO result = new RagRebuildResultVO(scope.name(), resultState, List.copyOf(jobIds));
        Map<String, Object> detail = baseAuditDetail(
                courseId,
                "REBUILD_RAG_INDEX",
                materialId == null ? "COURSE:" + courseId : "MATERIAL:" + materialId,
                RESOURCE_TYPE_INDEX);
        detail.put("jobKind", RagIndexJobKind.REBUILD.name());
        detail.put("jobId", String.join(",", jobIds));
        if (materialId != null) {
            detail.put("materialId", String.valueOf(materialId));
        }
        if (auditVersionId != null) {
            detail.put("versionId", String.valueOf(auditVersionId));
        }
        recordAuditInTx(AuditEventType.RAG_INDEX_REBUILD_REQUESTED, actor, meta, detail, null);
        completeIdempotency(idem.recordId(), result, nowUtc(),
                IndexErrorCodeConstants.INDEX_VERSION_CONFLICT);
        return result;
    }

    // =====================================================================================
    // 重试、取消、排除
    // =====================================================================================

    @Override
    public RagIndexJobActionVO retryJob(LoginUser actor,
                                        Long courseId,
                                        Long jobId,
                                        HttpRequestMeta meta,
                                        String requestPath) {
        CourseAccessRequirement requirement = maintenanceRequirement("RETRY_RAG_INDEX_JOB");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (jobId == null || jobId <= 0) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_NOT_FOUND);
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> retryJobInTx(actor, courseId, jobId, requirement, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_VERSION_CONFLICT);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[indexing][retry failed courseId={} jobId={} err={}]",
                    courseId, jobId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private RagIndexJobActionVO retryJobInTx(LoginUser actor,
                                             Long courseId,
                                             Long jobId,
                                             CourseAccessRequirement requirement,
                                             HttpRequestMeta meta,
                                             String requestPath) {
        CourseAccessContext access = courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:rag:retry", meta, requestPath);
        IndexJob snapshot = jobMapper.selectById(jobId);
        if (snapshot == null) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_NOT_FOUND);
        }
        courseAccessService.verifyResourceBelongsToCourse(
                courseId, snapshot.getCourseId(), actor, RESOURCE_TYPE_JOB,
                "RETRY_RAG_INDEX_JOB", meta, requestPath);
        CourseMaterial material = materialMapper.selectByIdForUpdate(snapshot.getMaterialId());
        CourseMaterialVersion version = versionMapper.selectInMaterialForUpdate(
                courseId, snapshot.getMaterialId(), snapshot.getVersionId());
        IndexJob job = jobMapper.selectByIdForUpdate(jobId);
        if (job == null || !Objects.equals(job.getCourseId(), courseId)) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_NOT_FOUND);
        }
        if (material == null
                || !Objects.equals(material.getCourseId(), courseId)
                || version == null) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }
        boolean failed = "FAILED".equals(job.getStatus());
        boolean spaceSwitchCancelled = "CANCELLED".equals(job.getStatus())
                && "VECTOR_SPACE_SWITCHED".equals(job.getLastFailureCode());
        if (!failed && !spaceSwitchCancelled) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }
        IndexJob latest = jobMapper.selectLatestByVersion(version.getId());
        if (latest == null || !Objects.equals(latest.getId(), job.getId())) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }
        if (Boolean.TRUE.equals(material.getDeleted()) || material.getPurgedAt() != null) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }
        boolean archived = CourseStatus.fromCode(access.course().getStatus()) == CourseStatus.ARCHIVED;
        String versionState = version.getState();
        if (MaterialVersionState.CANDIDATE.name().equals(versionState)) {
            if (archived) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
            }
        } else if (MaterialVersionState.CURRENT.name().equals(versionState)) {
            if (!Objects.equals(material.getCurrentVersionId(), version.getId())) {
                throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
            }
        } else {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }
        if (jobMapper.selectActiveByVersion(version.getId()) != null) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }

        Long actorId = actor.getUserId();
        String actorKey = String.valueOf(actorId);
        LocalDateTime now = nowUtc();
        RagCourseIndexState stateRow = stateMapper.selectCourseState(courseId);
        boolean paused = stateRow != null
                && IndexCourseState.REBUILD_REQUIRED.name().equals(stateRow.getState())
                && stateRow.getRequiredSpaceId() != null;
        Long vectorSpaceId;
        if (paused) {
            Long requiredSpaceId = stateRow.getRequiredSpaceId();
            if (MaterialVersionState.CURRENT.name().equals(versionState)) {
                RagCourseRebuildTarget target = stateMapper.selectTargetByScope(
                        courseId, requiredSpaceId, version.getId());
                if (target != null) {
                    if (IndexRebuildTargetState.EXCLUDED.name().equals(target.getState())) {
                        throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
                    }
                    if (IndexRebuildTargetState.FAILED.name().equals(target.getState())
                            || IndexRebuildTargetState.PENDING.name().equals(target.getState())) {
                        stateMapper.upsertTargetPreservingResolved(
                                courseId, requiredSpaceId, material.getId(), version.getId(), actorKey, now);
                    }
                }
            }
            vectorSpaceId = requiredSpaceId;
        } else {
            vectorSpaceId = currentActiveEmbeddingSpaceId();
        }

        IndexJob newJob = insertJob(
                courseId, material.getId(), version.getId(), job.getJobKind(),
                vectorSpaceId, actorKey, now);
        if (!MaterialIndexStatus.READY.name().equals(version.getIndexStatus())) {
            versionMapper.resetIndexForRestore(version.getId(), actorKey, now);
        }
        Map<String, Object> detail = baseAuditDetail(
                courseId,
                "RETRY_RAG_INDEX_JOB",
                "COURSE:" + courseId + ":JOB:" + jobId,
                RESOURCE_TYPE_JOB);
        detail.put("jobId", String.valueOf(newJob.getId()));
        detail.put("materialId", String.valueOf(material.getId()));
        detail.put("versionId", String.valueOf(version.getId()));
        detail.put("jobKind", job.getJobKind());
        recordAuditInTx(AuditEventType.RAG_INDEX_JOB_RETRIED, actor, meta, detail, null);
        return new RagIndexJobActionVO(
                String.valueOf(newJob.getId()), "PENDING", String.valueOf(version.getId()));
    }

    @Override
    public RagIndexJobActionVO cancelJob(LoginUser actor,
                                         Long courseId,
                                         Long jobId,
                                         HttpRequestMeta meta,
                                         String requestPath) {
        CourseAccessRequirement requirement = maintenanceRequirement("CANCEL_RAG_INDEX_JOB");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (jobId == null || jobId <= 0) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_NOT_FOUND);
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> cancelJobInTx(actor, courseId, jobId, requirement, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[indexing][cancel failed courseId={} jobId={} err={}]",
                    courseId, jobId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private RagIndexJobActionVO cancelJobInTx(LoginUser actor,
                                              Long courseId,
                                              Long jobId,
                                              CourseAccessRequirement requirement,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        CourseAccessContext access = courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:rag:cancel", meta, requestPath);
        IndexJob snapshot = jobMapper.selectById(jobId);
        if (snapshot == null) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_NOT_FOUND);
        }
        courseAccessService.verifyResourceBelongsToCourse(
                courseId, snapshot.getCourseId(), actor, RESOURCE_TYPE_JOB,
                "CANCEL_RAG_INDEX_JOB", meta, requestPath);
        CourseMaterial material = materialMapper.selectByIdForUpdate(snapshot.getMaterialId());
        CourseMaterialVersion version = versionMapper.selectInMaterialForUpdate(
                courseId, snapshot.getMaterialId(), snapshot.getVersionId());
        IndexJob job = jobMapper.selectByIdForUpdate(jobId);
        if (job == null || !Objects.equals(job.getCourseId(), courseId)) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_NOT_FOUND);
        }
        if (material == null
                || !Objects.equals(material.getCourseId(), courseId)
                || version == null) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }
        if (!MaterialVersionState.CANDIDATE.name().equals(version.getState())) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }
        if (CourseStatus.fromCode(access.course().getStatus()) == CourseStatus.ARCHIVED) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }
        if (!job.isActive()) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }
        String actorKey = String.valueOf(actor.getUserId());
        LocalDateTime now = nowUtc();
        if (jobMapper.cancelActiveById(jobId, "TEACHER_CANCELLED", actorKey, now) != 1) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }
        if (versionMapper.updateState(version.getId(), MaterialVersionState.CANDIDATE.name(),
                MaterialVersionState.INVALIDATED.name(), actorKey, now) != 1) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT);
        }
        stateMapper.markVersionPending(version.getId(), actorKey, now);
        Map<String, Object> detail = baseAuditDetail(
                courseId,
                "CANCEL_RAG_INDEX_JOB",
                "COURSE:" + courseId + ":JOB:" + jobId,
                RESOURCE_TYPE_JOB);
        detail.put("jobId", String.valueOf(jobId));
        detail.put("materialId", String.valueOf(material.getId()));
        detail.put("versionId", String.valueOf(version.getId()));
        detail.put("jobKind", job.getJobKind());
        recordAuditInTx(AuditEventType.RAG_INDEX_JOB_CANCELLED, actor, meta, detail, null);
        return new RagIndexJobActionVO(
                String.valueOf(jobId), "CANCELLED", String.valueOf(version.getId()));
    }

    @Override
    public RagIndexExcludeResultVO excludeTarget(LoginUser actor,
                                                 Long courseId,
                                                 Long targetId,
                                                 HttpRequestMeta meta,
                                                 String requestPath) {
        CourseAccessRequirement requirement = maintenanceRequirement("EXCLUDE_RAG_INDEX_TARGET");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (targetId == null || targetId <= 0) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_NOT_FOUND);
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> excludeTargetInTx(
                    actor, courseId, targetId, requirement, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[indexing][exclude failed courseId={} targetId={} err={}]",
                    courseId, targetId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private RagIndexExcludeResultVO excludeTargetInTx(LoginUser actor,
                                                      Long courseId,
                                                      Long targetId,
                                                      CourseAccessRequirement requirement,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:rag:exclude", meta, requestPath);
        RagCourseRebuildTarget snapshot = stateMapper.selectTargetById(targetId);
        if (snapshot == null) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_NOT_FOUND);
        }
        courseAccessService.verifyResourceBelongsToCourse(
                courseId, snapshot.getCourseId(), actor, RESOURCE_TYPE_TARGET,
                "EXCLUDE_RAG_INDEX_TARGET", meta, requestPath);
        RagCourseIndexState stateRow = stateMapper.selectCourseStateForUpdate(courseId);
        if (stateRow == null
                || !IndexCourseState.REBUILD_REQUIRED.name().equals(stateRow.getState())
                || stateRow.getRequiredSpaceId() == null
                || !Objects.equals(stateRow.getRequiredSpaceId(), snapshot.getSpaceId())) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_NOT_FOUND);
        }
        RagCourseRebuildTarget target = stateMapper.selectTargetByIdForUpdate(targetId);
        if (target == null
                || !Objects.equals(target.getCourseId(), courseId)
                || !Objects.equals(target.getSpaceId(), stateRow.getRequiredSpaceId())) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_NOT_FOUND);
        }
        if (!IndexRebuildTargetState.FAILED.name().equals(target.getState())) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_STATE_CONFLICT);
        }
        Long actorId = actor.getUserId();
        String actorKey = String.valueOf(actorId);
        LocalDateTime now = nowUtc();
        if (stateMapper.excludeTarget(targetId, actorId, actorKey, now) != 1) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_STATE_CONFLICT);
        }
        stateMapper.resumeCourseIfResolved(courseId, actorKey, now);
        RagCourseIndexState after = stateMapper.selectCourseState(courseId);
        String courseState = after == null || after.getState() == null
                ? IndexCourseState.READY.name()
                : after.getState();
        Map<String, Object> detail = baseAuditDetail(
                courseId,
                "EXCLUDE_RAG_INDEX_TARGET",
                "COURSE:" + courseId + ":TARGET:" + targetId,
                RESOURCE_TYPE_TARGET);
        detail.put("materialId", String.valueOf(target.getMaterialId()));
        detail.put("versionId", String.valueOf(target.getVersionId()));
        detail.put("targetState", IndexRebuildTargetState.EXCLUDED.name());
        recordAuditInTx(AuditEventType.RAG_INDEX_REBUILD_TARGET_EXCLUDED, actor, meta, detail, null);
        return new RagIndexExcludeResultVO(
                String.valueOf(targetId), IndexRebuildTargetState.EXCLUDED.name(), courseState);
    }

    // =====================================================================================
    // 恢复历史版本为新候选版本（复用同一物理原件）
    // =====================================================================================

    @Override
    public MaterialUploadResultVO restoreVersion(LoginUser actor,
                                                 Long courseId,
                                                 Long materialId,
                                                 Long versionId,
                                                 String idempotencyKey,
                                                 HttpRequestMeta meta,
                                                 String requestPath) {
        CourseAccessRequirement requirement = teacherWriteRequirement("RESTORE_MATERIAL_VERSION");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (materialId == null || materialId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "materialId 必须为正整数");
        }
        if (versionId == null || versionId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "versionId 必须为正整数");
        }
        if (!CourseRules.isValidIdempotencyKey(idempotencyKey)) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_IDEMPOTENCY_KEY_REQUIRED);
        }
        String scopeKey = String.valueOf(materialId);
        String requestHash = MaterialRules.sha256Hex(String.join("\u001F",
                IDEMPOTENCY_RESTORE,
                String.valueOf(courseId),
                String.valueOf(materialId),
                String.valueOf(versionId)));
        Long targetVersionId = versionId;
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> restoreVersionInTx(
                    actor, courseId, materialId, targetVersionId, requirement, idempotencyKey,
                    scopeKey, requestHash, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            return resolveDuplicateAfterRace(
                    actor, IDEMPOTENCY_RESTORE, scopeKey, idempotencyKey, requestHash,
                    MaterialUploadResultVO.class,
                    MaterialErrorCodeConstants.MATERIAL_IDEMPOTENCY_CONFLICT,
                    IndexErrorCodeConstants.INDEX_IDEMPOTENCY_IN_PROGRESS,
                    MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT,
                    MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[indexing][restore version failed courseId={} materialId={} versionId={} err={}]",
                    courseId, materialId, versionId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private MaterialUploadResultVO restoreVersionInTx(LoginUser actor,
                                                      Long courseId,
                                                      Long materialId,
                                                      Long versionId,
                                                      CourseAccessRequirement requirement,
                                                      String idempotencyKey,
                                                      String scopeKey,
                                                      String requestHash,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:material:replace", meta, requestPath);
        LocalDateTime now = nowUtc();
        IdempotencyStart<MaterialUploadResultVO> idem = beginIdempotency(
                actor, IDEMPOTENCY_RESTORE, scopeKey, idempotencyKey, requestHash, now,
                MaterialUploadResultVO.class,
                MaterialErrorCodeConstants.MATERIAL_IDEMPOTENCY_CONFLICT,
                IndexErrorCodeConstants.INDEX_IDEMPOTENCY_IN_PROGRESS,
                MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        if (idem.replay() != null) {
            return idem.replay();
        }

        CourseMaterial snapshot = materialMapper.selectByIdAny(materialId);
        if (snapshot == null || !courseId.equals(snapshot.getCourseId())) {
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    snapshot != null ? snapshot.getCourseId() : null,
                    actor,
                    RESOURCE_TYPE_MATERIAL,
                    "RESTORE_MATERIAL_VERSION",
                    meta,
                    requestPath
            );
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_FOUND);
        }
        CourseMaterial material = materialMapper.selectByIdForUpdate(materialId);
        if (material == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_FOUND);
        }
        if (Boolean.TRUE.equals(material.getDeleted())) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
        }
        if (material.getPurgedAt() != null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_PURGED);
        }
        if (versionMapper.selectCandidateByMaterial(materialId) != null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_CANDIDATE_EXISTS);
        }
        CourseMaterialVersion source = versionMapper.selectInMaterialForUpdate(
                courseId, materialId, versionId);
        if (source == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_NOT_FOUND);
        }
        if (MaterialVersionState.PURGED.name().equals(source.getState())) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
        }
        if (!MaterialVersionState.HISTORY.name().equals(source.getState())) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_NOT_PUBLISHABLE);
        }
        CourseMaterialFile file = source.getFileId() == null ? null : fileMapper.selectById(source.getFileId());
        if (file == null
                || !Objects.equals(file.getCourseId(), courseId)
                || file.getPurgedAt() != null
                || file.getPurgeRequestedAt() != null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
        }
        Path originalPath = fileStorage.findExistingObject(file.getStorageKey());
        if (originalPath == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
        }
        // 恢复旧版本必须重新检测隐藏内容，不得沿用旧版本的教师确认。
        MaterialHiddenContentStatus hiddenStatus = MaterialHiddenContentStatus.CLEAR;
        if (MaterialFileFormat.PPTX.name().equals(file.getFileFormat())) {
            hiddenStatus = hiddenContentInspector.inspect(originalPath).status();
        }

        Long actorId = actor.getUserId();
        String actorKey = String.valueOf(actorId);
        int nextVersionNo = versionMapper.maxVersionNo(materialId) + 1;
        CourseMaterialVersion restored = new CourseMaterialVersion();
        restored.setCourseId(courseId);
        restored.setMaterialId(materialId);
        restored.setFileId(file.getId());
        restored.setVersionNo(nextVersionNo);
        restored.setOriginalFileName(source.getOriginalFileName());
        restored.setState(MaterialVersionState.CANDIDATE.name());
        restored.setIndexStatus(MaterialIndexStatus.PENDING.name());
        restored.setHiddenContentStatus(hiddenStatus.name());
        restored.setCreator(actorKey);
        restored.setCreateTime(now);
        restored.setUpdater(actorKey);
        restored.setUpdateTime(now);
        versionMapper.insertVersion(restored);

        IndexJob job = insertJob(
                courseId, materialId, restored.getId(), RagIndexJobKind.REPLACE_INDEX.name(),
                null, actorKey, now);

        Map<String, Object> detail = baseAuditDetail(
                courseId,
                "RESTORE_HISTORY_VERSION",
                "MATERIAL:" + materialId + ":VERSION:" + restored.getId(),
                RESOURCE_TYPE_MATERIAL);
        detail.put("materialId", String.valueOf(materialId));
        detail.put("versionId", String.valueOf(restored.getId()));
        detail.put("jobId", String.valueOf(job.getId()));
        detail.put("jobKind", RagIndexJobKind.REPLACE_INDEX.name());
        recordAuditInTx(AuditEventType.MATERIAL_VERSION_REPLACED, actor, meta, detail, null);

        MaterialUploadResultVO result = new MaterialUploadResultVO(
                String.valueOf(materialId), String.valueOf(restored.getId()));
        completeIdempotency(idem.recordId(), result, nowUtc(),
                MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        return result;
    }

    // =====================================================================================
    // 内部辅助
    // =====================================================================================

    private CourseMaterial lockOwnedMaterialForTargetInTx(LoginUser actor,
                                                          Long courseId,
                                                          Long materialId,
                                                          String action,
                                                          HttpRequestMeta meta,
                                                          String requestPath) {
        CourseMaterial snapshot = materialMapper.selectByIdAny(materialId);
        if (snapshot == null || !courseId.equals(snapshot.getCourseId())) {
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    snapshot != null ? snapshot.getCourseId() : null,
                    actor,
                    RESOURCE_TYPE_MATERIAL,
                    action,
                    meta,
                    requestPath
            );
            throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_NOT_FOUND);
        }
        CourseMaterial locked = materialMapper.selectByIdForUpdate(materialId);
        if (locked == null) {
            throw new ServiceException(IndexErrorCodeConstants.INDEX_REBUILD_TARGET_NOT_FOUND);
        }
        return locked;
    }

    private IndexJob insertRebuildJob(Long courseId,
                                      Long materialId,
                                      Long versionId,
                                      RagIndexJobKind kind,
                                      Long vectorSpaceId,
                                      String actorKey,
                                      LocalDateTime now) {
        return insertJob(courseId, materialId, versionId, kind.name(), vectorSpaceId, actorKey, now);
    }

    private IndexJob insertJob(Long courseId,
                               Long materialId,
                               Long versionId,
                               String jobKind,
                               Long vectorSpaceId,
                               String actorKey,
                               LocalDateTime now) {
        IndexJob job = new IndexJob();
        job.setCourseId(courseId);
        job.setMaterialId(materialId);
        job.setVersionId(versionId);
        job.setJobKind(jobKind);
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
        return job;
    }

    private Long currentActiveEmbeddingSpaceId() {
        AiModelConfigVersion active = aiVersionMapper.selectActiveByModelType(AiModelType.EMBEDDING.name());
        return active == null ? null : active.getEmbeddingSpaceId();
    }

    private <T> IdempotencyStart<T> beginIdempotency(LoginUser actor,
                                                     String operation,
                                                     String scopeKey,
                                                     String idempotencyKey,
                                                     String requestHash,
                                                     LocalDateTime now,
                                                     Class<T> resultType,
                                                     ErrorCode conflictCode,
                                                     ErrorCode inProgressCode,
                                                     ErrorCode corruptReplayCode) {
        Long actorUserId = actor.getUserId();
        LocalDateTime expiresAt = now.plusHours(24);
        AiIdempotencyRecord existing = idempotencyMapper.selectByKey(
                actorUserId, operation, scopeKey, idempotencyKey);
        if (existing != null && isActiveIdempotency(existing, now)) {
            if (!Objects.equals(existing.getRequestHash(), requestHash)) {
                throw new ServiceException(conflictCode);
            }
            if (ACTIVE_STATE_COMPLETED.equals(existing.getState())) {
                return new IdempotencyStart<>(
                        parseStoredResult(existing.getResponseJson(), resultType, corruptReplayCode), null);
            }
            throw new ServiceException(inProgressCode);
        }
        Long recordId;
        if (existing != null) {
            int reclaimed = ACTIVE_STATE_COMPLETED.equals(existing.getState())
                    ? idempotencyMapper.reclaimExpired(existing.getId(), requestHash, now, expiresAt)
                    : idempotencyMapper.reclaimStaleInProgress(existing.getId(), requestHash, now, expiresAt);
            if (reclaimed != 1) {
                throw new ServiceException(inProgressCode);
            }
            recordId = existing.getId();
        } else {
            AiIdempotencyRecord record = new AiIdempotencyRecord();
            record.setActorUserId(actorUserId);
            record.setOperation(operation);
            record.setScopeKey(scopeKey);
            record.setIdemKey(idempotencyKey);
            record.setRequestHash(requestHash);
            record.setCreatedAt(now);
            record.setUpdatedAt(now);
            record.setExpiresAt(expiresAt);
            idempotencyMapper.insertRecord(record);
            recordId = record.getId();
        }
        return new IdempotencyStart<>(null, recordId);
    }

    private <T> T resolveDuplicateAfterRace(LoginUser actor,
                                            String operation,
                                            String scopeKey,
                                            String idempotencyKey,
                                            String requestHash,
                                            Class<T> resultType,
                                            ErrorCode conflictCode,
                                            ErrorCode inProgressCode,
                                            ErrorCode corruptReplayCode,
                                            ErrorCode fallbackCode) {
        AiIdempotencyRecord existing;
        try {
            existing = idempotencyMapper.selectByKey(
                    actor.getUserId(), operation, scopeKey, idempotencyKey);
        } catch (DataAccessException ex) {
            log.error("[indexing][idempotency lookup failed operation={} err={}]",
                    operation, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        LocalDateTime now = nowUtc();
        if (existing != null && isActiveIdempotency(existing, now)) {
            if (!Objects.equals(existing.getRequestHash(), requestHash)) {
                throw new ServiceException(conflictCode);
            }
            if (ACTIVE_STATE_COMPLETED.equals(existing.getState())) {
                return parseStoredResult(existing.getResponseJson(), resultType, corruptReplayCode);
            }
            throw new ServiceException(inProgressCode);
        }
        throw new ServiceException(fallbackCode);
    }

    private <T> void completeIdempotency(Long recordId, T result, LocalDateTime now, ErrorCode conflictCode) {
        String json;
        try {
            json = objectMapper.writeValueAsString(result);
        } catch (RuntimeException ex) {
            throw new ServiceException(conflictCode);
        }
        if (idempotencyMapper.complete(recordId, GlobalErrorCodeConstants.SUCCESS.code(), json, now) != 1) {
            throw new ServiceException(conflictCode);
        }
    }

    private <T> T parseStoredResult(String json, Class<T> resultType, ErrorCode failureCode) {
        if (json == null || json.isBlank()) {
            throw new ServiceException(failureCode);
        }
        try {
            T value = objectMapper.readValue(json, resultType);
            if (value == null) {
                throw new ServiceException(failureCode);
            }
            return value;
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ServiceException(failureCode);
        }
    }

    private RagIndexVersionProgressVO toVersionProgress(IndexVersionRow row) {
        String jobFailureCode = sanitizedFailureCode(row.getJobFailureCode());
        String versionFailureCode = sanitizedFailureCode(row.getVersionFailureCode());
        String failureCode = jobFailureCode != null ? jobFailureCode : versionFailureCode;
        String failureReason = IndexFailureMessages.sanitizeReason(failureCode, null);
        boolean activeJob = row.getJobStatus() != null && ACTIVE_JOB_STATUSES.contains(row.getJobStatus());
        boolean hiddenConfirmed = row.getHiddenConfirmedBy() != null && row.getHiddenConfirmedAt() != null;
        return new RagIndexVersionProgressVO(
                str(row.getMaterialId()),
                row.getMaterialName(),
                row.getVisibility(),
                str(row.getVersionId()),
                row.getVersionNo(),
                row.getVersionState(),
                row.getIndexStatus(),
                row.getHiddenContentStatus(),
                hiddenConfirmed,
                str(row.getJobId()),
                row.getJobKind(),
                row.getJobStatus(),
                row.getStage(),
                row.getTotalChunks() == null ? 0 : row.getTotalChunks(),
                row.getCompletedChunks() == null ? 0 : row.getCompletedChunks(),
                row.getRetryCount() == null ? 0 : row.getRetryCount(),
                row.getMaxRetries() == null ? 0 : row.getMaxRetries(),
                failureCode,
                failureReason,
                activeJob,
                UtcTimeUtils.formatUtc(row.getNextAttemptAt()),
                UtcTimeUtils.formatUtc(row.getJobCreateTime()),
                UtcTimeUtils.formatUtc(row.getJobStartedAt()),
                UtcTimeUtils.formatUtc(row.getJobUpdateTime()),
                UtcTimeUtils.formatUtc(row.getJobFinishedAt())
        );
    }

    private Map<String, Object> baseAuditDetail(Long courseId, String action, String scope, String resourceType) {
        Map<String, Object> detail = new LinkedHashMap<>();
        if (courseId != null) {
            detail.put("courseId", String.valueOf(courseId));
        }
        detail.put("action", action);
        detail.put("resourceType", resourceType);
        detail.put("scope", scope);
        return detail;
    }

    private void recordAuditInTx(AuditEventType eventType,
                                 LoginUser actor,
                                 HttpRequestMeta meta,
                                 Map<String, Object> detail,
                                 String reasonCode) {
        auditLogService.recordInCurrentTx(
                eventType,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                reasonCode,
                detail
        );
    }

    private static CourseAccessRequirement teacherReadRequirement(String action) {
        return new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, action);
    }

    private static CourseAccessRequirement teacherWriteRequirement(String action) {
        return new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, WRITABLE_COURSE_STATUSES, action);
    }

    private static CourseAccessRequirement maintenanceRequirement(String action) {
        return new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, MAINTENANCE_COURSE_STATUSES, action);
    }

    private static String resolveCourseState(RagCourseIndexState stateRow) {
        if (stateRow != null && IndexCourseState.REBUILD_REQUIRED.name().equals(stateRow.getState())) {
            return IndexCourseState.REBUILD_REQUIRED.name();
        }
        return IndexCourseState.READY.name();
    }

    private static String sanitizedFailureCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return IndexFailureMessages.normalizeCode(raw);
    }

    private static boolean isActiveIdempotency(AiIdempotencyRecord record, LocalDateTime now) {
        return record.getExpiresAt() != null && record.getExpiresAt().isAfter(now);
    }

    private static <T> List<T> safeList(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static String str(Long value) {
        return value == null ? null : String.valueOf(value);
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
