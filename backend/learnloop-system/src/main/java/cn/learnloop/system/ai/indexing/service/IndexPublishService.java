package cn.learnloop.system.ai.indexing.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.system.ai.domain.entity.AiEmbeddingSpace;
import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.entity.AiRuntimeControl;
import cn.learnloop.system.ai.indexing.config.IndexingProperties;
import cn.learnloop.system.ai.indexing.domain.entity.IndexJob;
import cn.learnloop.system.ai.indexing.domain.entity.RagChunkSet;
import cn.learnloop.system.ai.indexing.domain.enums.IndexJobStage;
import cn.learnloop.system.ai.indexing.mapper.IndexContentMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexJobMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import cn.learnloop.system.ai.indexing.support.EmbeddingInputBuilder;
import cn.learnloop.system.ai.indexing.support.IndexFailureMessages;
import cn.learnloop.system.ai.indexing.support.VectorLiteralValidator;
import cn.learnloop.system.ai.mapper.AiEmbeddingSpaceMapper;
import cn.learnloop.system.ai.mapper.AiModelConfigVersionMapper;
import cn.learnloop.system.ai.mapper.AiRuntimeControlMapper;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialFile;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialHiddenContentStatus;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.domain.enums.MaterialVisibility;
import cn.learnloop.system.ai.material.mapper.CourseMaterialFileMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.service.MaterialVersionGuard;
import cn.learnloop.system.ai.material.storage.MaterialFileStorage;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.mapper.CourseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * 索引发布短事务：按 {@code course -> material -> version -> job} 加锁，复核当前向量空间、完整性、
 * 可见性与隐藏内容确认后原子切换候选版本或激活维护重建结果；任何失败/阻塞/取消均仅影响本任务。
 */
@Service
@RequiredArgsConstructor
public class IndexPublishService {

    public static final String ACTOR = "index-worker";

    public enum PublishStatus {
        PUBLISHED,
        BLOCKED,
        FAILED,
        CANCELLED,
        STALE
    }

    public record PublishResult(PublishStatus status, String failureCode) {
        static PublishResult of(PublishStatus status, String failureCode) {
            return new PublishResult(status, failureCode);
        }
    }

    private static final class AbortPublishException extends RuntimeException {
        AbortPublishException() {
            super(null, null, false, false);
        }
    }

    private final CourseMapper courseMapper;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final CourseMaterialFileMapper fileMapper;
    private final IndexJobMapper jobMapper;
    private final IndexContentMapper contentMapper;
    private final IndexStateMapper stateMapper;
    private final AiModelConfigVersionMapper aiVersionMapper;
    private final AiEmbeddingSpaceMapper spaceMapper;
    private final AiRuntimeControlMapper runtimeControlMapper;
    private final MaterialVersionGuard versionGuard;
    private final MaterialFileStorage fileStorage;
    private final IndexingProperties properties;
    private final Clock clock;
    private final PlatformTransactionManager transactionManager;

    public PublishResult publish(IndexJob initialJob, String leaseToken) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            PublishResult result = tx.execute(status -> publishInTx(initialJob, leaseToken));
            return result == null ? PublishResult.of(PublishStatus.STALE, null) : result;
        } catch (AbortPublishException ex) {
            return PublishResult.of(PublishStatus.STALE, null);
        }
    }

    private PublishResult publishInTx(IndexJob initialJob, String leaseToken) {
        LocalDateTime now = nowUtc();
        Course course = courseMapper.selectActiveByIdForUpdate(initialJob.getCourseId());
        if (course == null) {
            return failWithoutLocks(initialJob, leaseToken, now, "MATERIAL_NOT_AVAILABLE");
        }
        CourseMaterial material = materialMapper.selectByIdForUpdate(initialJob.getMaterialId());
        if (material == null || !Objects.equals(course.getId(), material.getCourseId())) {
            return failWithoutLocks(initialJob, leaseToken, now, "MATERIAL_NOT_AVAILABLE");
        }
        CourseMaterialVersion version = versionMapper.selectInMaterialForUpdate(
                initialJob.getCourseId(), initialJob.getMaterialId(), initialJob.getVersionId());
        IndexJob job = jobMapper.selectByIdForUpdate(initialJob.getId());
        if (job == null || !"RUNNING".equals(job.getStatus()) || !Objects.equals(leaseToken, job.getLeaseToken())) {
            return PublishResult.of(PublishStatus.STALE, null);
        }
        if (version == null) {
            return cancelJobLocked(job, now, "VERSION_NOT_PUBLISHABLE");
        }
        if (Boolean.TRUE.equals(material.getDeleted())) {
            return failJobLocked(job, leaseToken, now, "MATERIAL_DELETED");
        }
        if (material.getPurgedAt() != null) {
            return failJobLocked(job, leaseToken, now, "MATERIAL_PURGED");
        }

        PublishResult modelCheck = checkModelAndSpace(job, leaseToken, now);
        if (modelCheck != null) {
            return modelCheck;
        }

        PublishResult completeness = verifyCompleteness(job, leaseToken, now);
        if (completeness != null) {
            return completeness;
        }

        String versionState = version.getState();
        if (MaterialVersionState.CANDIDATE.name().equals(versionState)) {
            return publishCandidate(course, material, version, job, leaseToken, now);
        }
        if (MaterialVersionState.CURRENT.name().equals(versionState)) {
            if (!Objects.equals(material.getCurrentVersionId(), version.getId())) {
                return cancelJobLocked(job, now, "VERSION_SUPERSEDED");
            }
            return publishCurrent(course, material, version, job, leaseToken, now);
        }
        return cancelJobLocked(job, now, "VERSION_NOT_PUBLISHABLE");
    }

    private PublishResult checkModelAndSpace(IndexJob job, String leaseToken, LocalDateTime now) {
        AiRuntimeControl control = runtimeControlMapper.selectControl();
        if (control == null || Boolean.TRUE.equals(control.getGlobalDisabled())) {
            return blockJobLocked(job, leaseToken, now, "MODEL_UNAVAILABLE");
        }
        AiModelConfigVersion active = aiVersionMapper.selectActiveByModelType("EMBEDDING");
        if (active == null || active.getEmbeddingSpaceId() == null) {
            return blockJobLocked(job, leaseToken, now, "MODEL_UNAVAILABLE");
        }
        if (!VectorLiteralValidator.validDimensions(active.getDimensions())
                || !EmbeddingInputBuilder.EMBEDDING_INPUT_VERSION.equals(active.getInputProcessingVersion())) {
            return failJobLocked(job, leaseToken, now, "CONFIG_UNSUPPORTED");
        }
        AiEmbeddingSpace space = spaceMapper.selectSpaceById(active.getEmbeddingSpaceId());
        if (space == null || space.getRetiredAt() != null) {
            return failJobLocked(job, leaseToken, now, "CONFIG_UNSUPPORTED");
        }
        if (!Objects.equals(space.getDimensions(), active.getDimensions())) {
            return failJobLocked(job, leaseToken, now, "CONFIG_UNSUPPORTED");
        }
        if (job.getVectorSpaceId() == null) {
            return failJobLocked(job, leaseToken, now, "INCOMPLETE_EMBEDDING");
        }
        if (!Objects.equals(job.getVectorSpaceId(), space.getId())) {
            return cancelJobLocked(job, now, "VECTOR_SPACE_SWITCHED");
        }
        return null;
    }

    private PublishResult verifyCompleteness(IndexJob job, String leaseToken, LocalDateTime now) {
        if (job.getChunkSetId() == null) {
            return failJobLocked(job, leaseToken, now, "INCOMPLETE_EMBEDDING");
        }
        RagChunkSet chunkSet = contentMapper.selectChunkSetById(job.getChunkSetId());
        if (chunkSet == null
                || !Objects.equals(chunkSet.getCourseId(), job.getCourseId())
                || !Objects.equals(chunkSet.getMaterialId(), job.getMaterialId())
                || !Objects.equals(chunkSet.getVersionId(), job.getVersionId())) {
            return failJobLocked(job, leaseToken, now, "INCOMPLETE_EMBEDDING");
        }
        int total = chunkSet.getTotalChunks() == null ? 0 : chunkSet.getTotalChunks();
        if (total <= 0) {
            return failJobLocked(job, leaseToken, now, "INCOMPLETE_EMBEDDING");
        }
        long chunkCount = contentMapper.countChunksBySetId(chunkSet.getId());
        long embeddingCount = contentMapper.countEmbeddingsBySetAndSpace(chunkSet.getId(), job.getVectorSpaceId());
        if (chunkCount != total || embeddingCount != total) {
            return failJobLocked(job, leaseToken, now, "INCOMPLETE_EMBEDDING");
        }
        return null;
    }

    private PublishResult publishCandidate(Course course,
                                           CourseMaterial material,
                                           CourseMaterialVersion version,
                                           IndexJob job,
                                           String leaseToken,
                                           LocalDateTime now) {
        CourseStatus courseStatus = CourseStatus.fromCode(course.getStatus());
        if (courseStatus == CourseStatus.ARCHIVED) {
            return cancelJobLocked(job, now, "COURSE_ARCHIVED");
        }
        MaterialVersionGuard.GuardedMaterialVersion guarded;
        try {
            guarded = versionGuard.requirePublishableInTx(
                    job.getCourseId(), job.getMaterialId(), job.getVersionId());
        } catch (ServiceException ex) {
            return mapGuardFailure(job, leaseToken, now, ex);
        }
        CourseMaterialVersion current = versionMapper.selectCurrentByMaterial(material.getId());
        Long oldCurrentId = current != null ? current.getId() : material.getCurrentVersionId();
        if (oldCurrentId != null) {
            CourseMaterialVersion oldLocked = versionMapper.selectInMaterialForUpdate(
                    job.getCourseId(), job.getMaterialId(), oldCurrentId);
            if (oldLocked != null && MaterialVersionState.CURRENT.name().equals(oldLocked.getState())) {
                if (versionMapper.updateState(oldCurrentId, MaterialVersionState.CURRENT.name(),
                        MaterialVersionState.HISTORY.name(), ACTOR, now) != 1) {
                    throw new AbortPublishException();
                }
            }
        }
        if (versionMapper.updateState(version.getId(), MaterialVersionState.CANDIDATE.name(),
                MaterialVersionState.CURRENT.name(), ACTOR, now) != 1) {
            throw new AbortPublishException();
        }
        if (stateMapper.switchCurrentVersion(
                material.getId(), job.getCourseId(), oldCurrentId, material.getVersion(),
                version.getId(), ACTOR, now) != 1) {
            throw new AbortPublishException();
        }
        if (oldCurrentId != null) {
            contentMapper.deactivateChunkSetsByVersion(
                    job.getCourseId(), job.getMaterialId(), oldCurrentId, ACTOR, now);
        }
        contentMapper.deactivateChunkSetsByVersion(
                job.getCourseId(), job.getMaterialId(), version.getId(), ACTOR, now);
        if (contentMapper.activateChunkSet(job.getChunkSetId(), ACTOR, now) != 1) {
            throw new AbortPublishException();
        }
        stateMapper.markVersionReady(
                job.getCourseId(), job.getMaterialId(), version.getId(), ACTOR, now);
        if (oldCurrentId != null) {
            jobMapper.cancelActiveByVersion(oldCurrentId, "VERSION_SUPERSEDED", ACTOR, now);
            stateMapper.markVersionPending(oldCurrentId, ACTOR, now);
            stateMapper.deleteTargetsByVersion(job.getCourseId(), oldCurrentId);
        }
        if (jobMapper.markSuccess(job.getId(), leaseToken, now) != 1) {
            throw new AbortPublishException();
        }
        stateMapper.resumeCourseIfResolved(job.getCourseId(), ACTOR, now);
        return PublishResult.of(PublishStatus.PUBLISHED, null);
    }

    private PublishResult publishCurrent(Course course,
                                         CourseMaterial material,
                                         CourseMaterialVersion version,
                                         IndexJob job,
                                         String leaseToken,
                                         LocalDateTime now) {
        if (MaterialVisibility.ALL_COURSE.name().equals(material.getVisibility())
                && !MaterialVersionGuard.isOpenableForStudents(version)) {
            if (MaterialHiddenContentStatus.INDETERMINATE.name().equals(version.getHiddenContentStatus())) {
                return blockJobLocked(job, leaseToken, now, "HIDDEN_CONTENT_INDETERMINATE");
            }
            return blockJobLocked(job, leaseToken, now, "HIDDEN_CONTENT_UNCONFIRMED");
        }
        CourseMaterialFile file = version.getFileId() == null ? null : fileMapper.selectById(version.getFileId());
        if (file == null || file.getPurgedAt() != null || file.getPurgeRequestedAt() != null
                || !fileStorage.exists(file.getStorageKey())) {
            return failJobLocked(job, leaseToken, now, "MATERIAL_ORIGINAL_MISSING");
        }
        contentMapper.deactivateChunkSetsByVersion(
                job.getCourseId(), job.getMaterialId(), version.getId(), ACTOR, now);
        if (contentMapper.activateChunkSet(job.getChunkSetId(), ACTOR, now) != 1) {
            throw new AbortPublishException();
        }
        stateMapper.markVersionReady(
                job.getCourseId(), job.getMaterialId(), version.getId(), ACTOR, now);
        stateMapper.markTargetReady(
                job.getCourseId(), job.getVectorSpaceId(), version.getId(), ACTOR, now);
        if (jobMapper.markSuccess(job.getId(), leaseToken, now) != 1) {
            throw new AbortPublishException();
        }
        stateMapper.resumeCourseIfResolved(job.getCourseId(), ACTOR, now);
        return PublishResult.of(PublishStatus.PUBLISHED, null);
    }

    private PublishResult mapGuardFailure(IndexJob job, String leaseToken, LocalDateTime now, ServiceException ex) {
        Integer code = ex.getCode();
        if (Objects.equals(code, CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED.code())) {
            return cancelJobLocked(job, now, "COURSE_ARCHIVED");
        }
        if (Objects.equals(code, MaterialErrorCodeConstants.MATERIAL_HIDDEN_CONTENT_UNCONFIRMED.code())) {
            return blockJobLocked(job, leaseToken, now, "HIDDEN_CONTENT_UNCONFIRMED");
        }
        if (Objects.equals(code, MaterialErrorCodeConstants.MATERIAL_HIDDEN_CONTENT_INDETERMINATE.code())) {
            return blockJobLocked(job, leaseToken, now, "HIDDEN_CONTENT_INDETERMINATE");
        }
        if (Objects.equals(code, MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING.code())) {
            return failJobLocked(job, leaseToken, now, "MATERIAL_ORIGINAL_MISSING");
        }
        if (Objects.equals(code, MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE.code())) {
            return failJobLocked(job, leaseToken, now, "MATERIAL_NOT_AVAILABLE");
        }
        if (Objects.equals(code, MaterialErrorCodeConstants.MATERIAL_VERSION_NOT_PUBLISHABLE.code())
                || Objects.equals(code, MaterialErrorCodeConstants.MATERIAL_VERSION_NOT_FOUND.code())) {
            return cancelJobLocked(job, now, "VERSION_NOT_PUBLISHABLE");
        }
        return failJobLocked(job, leaseToken, now, "VERSION_NOT_PUBLISHABLE");
    }

    private PublishResult failWithoutLocks(IndexJob job, String leaseToken, LocalDateTime now, String code) {
        String reason = IndexFailureMessages.reasonFor(code);
        stateMapper.markVersionFailed(job.getCourseId(), job.getMaterialId(), job.getVersionId(),
                code, reason, ACTOR, now);
        if (job.getVectorSpaceId() != null) {
            stateMapper.markTargetFailed(job.getCourseId(), job.getVectorSpaceId(), job.getVersionId(),
                    code, reason, ACTOR, now);
        }
        int updated = jobMapper.markFailed(job.getId(), leaseToken, now, code, reason);
        if (updated != 1) {
            throw new AbortPublishException();
        }
        return PublishResult.of(PublishStatus.FAILED, code);
    }

    private PublishResult failJobLocked(IndexJob job, String leaseToken, LocalDateTime now, String code) {
        String reason = IndexFailureMessages.reasonFor(code);
        stateMapper.markVersionFailed(job.getCourseId(), job.getMaterialId(), job.getVersionId(),
                code, reason, ACTOR, now);
        if (job.getVectorSpaceId() != null) {
            stateMapper.markTargetFailed(job.getCourseId(), job.getVectorSpaceId(), job.getVersionId(),
                    code, reason, ACTOR, now);
        }
        if (jobMapper.markFailed(job.getId(), leaseToken, now, code, reason) != 1) {
            throw new AbortPublishException();
        }
        return PublishResult.of(PublishStatus.FAILED, code);
    }

    private PublishResult blockJobLocked(IndexJob job, String leaseToken, LocalDateTime now, String code) {
        String reason = IndexFailureMessages.reasonFor(code);
        LocalDateTime next = now.plus(properties.getBlockedRecheck());
        if (jobMapper.markBlocked(job.getId(), leaseToken, now, next, code, reason) != 1) {
            throw new AbortPublishException();
        }
        stateMapper.markVersionPending(job.getVersionId(), ACTOR, now);
        return PublishResult.of(PublishStatus.BLOCKED, code);
    }

    private PublishResult cancelJobLocked(IndexJob job, LocalDateTime now, String code) {
        if (jobMapper.cancelActiveById(job.getId(), code, ACTOR, now) != 1) {
            return PublishResult.of(PublishStatus.STALE, null);
        }
        stateMapper.markVersionPending(job.getVersionId(), ACTOR, now);
        return PublishResult.of(PublishStatus.CANCELLED, code);
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
