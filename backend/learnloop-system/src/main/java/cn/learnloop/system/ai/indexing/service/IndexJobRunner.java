package cn.learnloop.system.ai.indexing.service;

import cn.learnloop.system.ai.domain.entity.AiEmbeddingSpace;
import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.entity.AiRuntimeControl;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.indexing.config.IndexingProperties;
import cn.learnloop.system.ai.indexing.domain.entity.IndexJob;
import cn.learnloop.system.ai.indexing.domain.entity.RagChunkSet;
import cn.learnloop.system.ai.indexing.domain.entity.RagChunkEmbedding;
import cn.learnloop.system.ai.indexing.domain.entity.RagDocumentChunk;
import cn.learnloop.system.ai.indexing.domain.enums.IndexJobStage;
import cn.learnloop.system.ai.indexing.mapper.IndexContentMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexJobMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import cn.learnloop.system.ai.indexing.parser.DocumentChunk;
import cn.learnloop.system.ai.indexing.parser.MaterialDocumentParser;
import cn.learnloop.system.ai.indexing.parser.MaterialParseException;
import cn.learnloop.system.ai.indexing.parser.ParseInput;
import cn.learnloop.system.ai.indexing.parser.ParseLimits;
import cn.learnloop.system.ai.indexing.parser.ParsedMaterial;
import cn.learnloop.system.ai.indexing.service.IndexPublishService.PublishResult;
import cn.learnloop.system.ai.indexing.support.ChunkingProfileResolver;
import cn.learnloop.system.ai.indexing.support.EmbeddingInputBuilder;
import cn.learnloop.system.ai.indexing.support.IndexFailureMessages;
import cn.learnloop.system.ai.indexing.support.IndexPreviewCodec;
import cn.learnloop.system.ai.indexing.support.IndexRetryPolicy;
import cn.learnloop.system.ai.indexing.support.VectorLiteralValidator;
import cn.learnloop.system.ai.mapper.AiEmbeddingSpaceMapper;
import cn.learnloop.system.ai.mapper.AiModelConfigVersionMapper;
import cn.learnloop.system.ai.mapper.AiRuntimeControlMapper;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialFile;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.mapper.CourseMaterialFileMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.storage.MaterialFileStorage;
import cn.learnloop.system.ai.service.model.AiCallCancelledException;
import cn.learnloop.system.ai.service.model.AiCallExecutor;
import cn.learnloop.system.ai.service.model.AiCallOutput;
import cn.learnloop.system.ai.service.model.AiCallResult;
import cn.learnloop.system.ai.service.model.DynamicAiModelRegistry;
import cn.learnloop.system.ai.service.model.ModelLease;
import cn.learnloop.system.ai.service.monitoring.AiDimensionMismatchException;
import cn.learnloop.system.ai.service.monitoring.AiMalformedResponseException;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.mapper.CourseMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 单个已认领索引任务的执行编排：SAFETY_CHECK → PARSING → EMBEDDING → PUBLISH。
 * <p>解析与模型调用都在事务外执行；每批向量写入与阶段推进使用短事务 + 租约令牌条件更新，
 * 陈旧执行者不能写入进度、向量或发布版本。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class IndexJobRunner {

    private static final String ACTOR = IndexPublishService.ACTOR;

    private static final class LeaseLostException extends RuntimeException {
        LeaseLostException() {
            super(null, null, false, false);
        }
    }

    private static final class StopExecution extends RuntimeException {
        private final String result;

        StopExecution(String result) {
            super(null, null, false, false);
            this.result = result;
        }
    }

    private static final class StaleLeaseException extends RuntimeException {
        StaleLeaseException() {
            super(null, null, false, false);
        }
    }

    private static final class ModelUnavailableDuringWrite extends RuntimeException {
        ModelUnavailableDuringWrite() {
            super(null, null, false, false);
        }
    }

    private static final class SpaceChangedDuringWrite extends RuntimeException {
        SpaceChangedDuringWrite() {
            super(null, null, false, false);
        }
    }

    private static final class ConfigChangedDuringWrite extends RuntimeException {
        ConfigChangedDuringWrite() {
            super(null, null, false, false);
        }
    }

    private static final class BindingBlocked extends RuntimeException {
        BindingBlocked() {
            super(null, null, false, false);
        }
    }

    private static final class BindingCancelled extends RuntimeException {
        BindingCancelled() {
            super(null, null, false, false);
        }
    }

    private static final class BindingFatal extends RuntimeException {
        BindingFatal() {
            super(null, null, false, false);
        }
    }

    private record Snapshot(Course course,
                            CourseMaterial material,
                            CourseMaterialVersion version,
                            CourseMaterialFile file,
                            Path filePath) {
    }

    private record ModelBinding(AiModelConfigVersion active, AiEmbeddingSpace space) {
    }

    private record EmbeddedBatch(List<String> literals) {
    }

    private final IndexJobMapper jobMapper;
    private final IndexContentMapper contentMapper;
    private final IndexStateMapper stateMapper;
    private final CourseMapper courseMapper;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final CourseMaterialFileMapper fileMapper;
    private final MaterialFileStorage fileStorage;
    private final MaterialDocumentParser parser;
    private final IndexPreviewCodec previewCodec;
    private final AiModelConfigVersionMapper aiVersionMapper;
    private final AiEmbeddingSpaceMapper spaceMapper;
    private final AiRuntimeControlMapper runtimeControlMapper;
    private final DynamicAiModelRegistry modelRegistry;
    private final AiCallExecutor callExecutor;
    private final IndexPublishService publishService;
    private final IndexingProperties properties;
    private final Clock clock;
    private final PlatformTransactionManager transactionManager;

    /**
     * 执行任务并返回终态/挂起结果：SUCCEEDED、FAILED、BLOCKED、CANCELLED、RETRY_WAIT、STALE 或 ERROR。
     */
    public String run(IndexJob claimed, String leaseToken) {
        try {
            return execute(claimed, leaseToken);
        } catch (StopExecution stop) {
            return stop.result;
        } catch (LeaseLostException stale) {
            return "STALE";
        } catch (RuntimeException ex) {
            log.warn("[indexing][job run failed jobId={} err={}]", claimed.getId(), ex.getClass().getSimpleName());
            return "ERROR";
        }
    }

    private String execute(IndexJob claimed, String leaseToken) {
        LocalDateTime now = nowUtc();
        IndexJob initial = jobMapper.selectById(claimed.getId());
        if (initial == null || !"RUNNING".equals(initial.getStatus())
                || !Objects.equals(leaseToken, initial.getLeaseToken())) {
            return "STALE";
        }
        LocalDateTime startedAt = initial.getStartedAt() != null ? initial.getStartedAt() : now;
        LocalDateTime deadline = startedAt.plus(properties.getBudget());

        Snapshot snapshot = safetyCheck(initial, leaseToken, deadline);
        IndexJobStage stage = parseStage(initial.getStage());
        if (stage.isAtLeast(IndexJobStage.PUBLISH)) {
            IndexJob fresh = ensureAlive(initial.getId(), leaseToken, deadline);
            PublishResult published = publishService.publish(fresh, leaseToken);
            return runResult(published.status());
        }

        RagChunkSet chunkSet = ensureChunkSet(initial, leaseToken, snapshot, deadline);
        Long vectorSpaceId = initial.getVectorSpaceId();
        if (stage.isAtLeast(IndexJobStage.EMBEDDING) && initial.getChunkSetId() != null
                && initial.getChunkSetId().equals(chunkSet.getId()) && vectorSpaceId != null) {
            // 保持已有绑定空间，稍后在 embedding 阶段校验其仍为当前空间
        }
        IndexJob afterChunk = jobMapper.selectById(initial.getId());
        if (afterChunk == null || !"RUNNING".equals(afterChunk.getStatus())
                || !Objects.equals(leaseToken, afterChunk.getLeaseToken())) {
            throw new LeaseLostException();
        }
        Long boundSpaceId = afterChunk.getVectorSpaceId();
        embedChunks(initial, leaseToken, chunkSet, boundSpaceId, deadline);
        IndexJob refreshed = jobMapper.selectById(initial.getId());
        if (refreshed == null || !"RUNNING".equals(refreshed.getStatus())
                || !Objects.equals(leaseToken, refreshed.getLeaseToken())) {
            throw new LeaseLostException();
        }
        if (!updateStage(initial.getId(), leaseToken, IndexJobStage.PUBLISH)) {
            throw new LeaseLostException();
        }
        IndexJob publishJob = jobMapper.selectById(initial.getId());
        if (publishJob == null || !"RUNNING".equals(publishJob.getStatus())
                || !Objects.equals(leaseToken, publishJob.getLeaseToken())) {
            throw new LeaseLostException();
        }
        PublishResult published = publishService.publish(publishJob, leaseToken);
        return runResult(published.status());
    }

    private String runResult(IndexPublishService.PublishStatus status) {
        return status == IndexPublishService.PublishStatus.PUBLISHED ? "SUCCEEDED" : status.name();
    }

    private IndexJobStage parseStage(String raw) {
        if (raw == null || raw.isBlank()) {
            return IndexJobStage.SAFETY_CHECK;
        }
        try {
            return IndexJobStage.valueOf(raw);
        } catch (IllegalArgumentException ex) {
            return IndexJobStage.SAFETY_CHECK;
        }
    }

    private Snapshot safetyCheck(IndexJob job, String leaseToken, LocalDateTime deadline) {
        ensureAlive(job.getId(), leaseToken, deadline);
        Course course = courseMapper.selectActiveById(job.getCourseId());
        if (course == null) {
            stopTerminal(job.getId(), leaseToken, "MATERIAL_NOT_AVAILABLE");
        }
        CourseMaterial material = materialMapper.selectByIdAny(job.getMaterialId());
        if (material == null || !Objects.equals(material.getCourseId(), job.getCourseId())) {
            stopTerminal(job.getId(), leaseToken, "MATERIAL_NOT_AVAILABLE");
        }
        if (material.getPurgedAt() != null) {
            stopTerminal(job.getId(), leaseToken, "MATERIAL_PURGED");
        }
        if (Boolean.TRUE.equals(material.getDeleted())) {
            stopTerminal(job.getId(), leaseToken, "MATERIAL_DELETED");
        }
        CourseMaterialVersion version = versionMapper.selectById(job.getVersionId());
        if (version == null
                || !Objects.equals(version.getCourseId(), job.getCourseId())
                || !Objects.equals(version.getMaterialId(), job.getMaterialId())) {
            stopCancel(job.getId(), leaseToken, "VERSION_NOT_PUBLISHABLE");
        }
        String versionState = version.getState();
        if (MaterialVersionState.CANDIDATE.name().equals(versionState)) {
            if (CourseStatus.fromCode(course.getStatus()) == CourseStatus.ARCHIVED) {
                stopCancel(job.getId(), leaseToken, "COURSE_ARCHIVED");
            }
        } else if (MaterialVersionState.CURRENT.name().equals(versionState)) {
            if (!Objects.equals(material.getCurrentVersionId(), version.getId())) {
                stopCancel(job.getId(), leaseToken, "VERSION_SUPERSEDED");
            }
        } else {
            stopCancel(job.getId(), leaseToken, "VERSION_NOT_PUBLISHABLE");
        }
        CourseMaterialFile file = version.getFileId() == null ? null : fileMapper.selectById(version.getFileId());
        if (file == null || file.getPurgedAt() != null || file.getPurgeRequestedAt() != null) {
            stopTerminal(job.getId(), leaseToken, "MATERIAL_ORIGINAL_MISSING");
        }
        Path path = fileStorage.findExistingObject(file.getStorageKey());
        if (path == null) {
            stopTerminal(job.getId(), leaseToken, "MATERIAL_ORIGINAL_MISSING");
        }
        return new Snapshot(course, material, version, file, path);
    }

    private RagChunkSet ensureChunkSet(IndexJob job, String leaseToken, Snapshot snapshot, LocalDateTime deadline) {
        Integer maxInputLength = null;
        AiModelConfigVersion active = aiVersionMapper.selectActiveByModelType(AiModelType.EMBEDDING.name());
        if (active != null) {
            maxInputLength = active.getMaxInputLength();
        }
        ChunkingProfileResolver.ResolvedChunking resolved;
        try {
            resolved = ChunkingProfileResolver.resolve(maxInputLength);
        } catch (IllegalArgumentException ex) {
            stopTerminal(job.getId(), leaseToken, "CONFIG_UNSUPPORTED");
            throw new IllegalStateException("unreachable");
        }
        String sha = snapshot.file().getSha256();
        if (job.getChunkSetId() != null) {
            RagChunkSet existing = contentMapper.selectChunkSetById(job.getChunkSetId());
            if (chunkSetMatches(existing, snapshot, resolved.profile()) && chunkSetValid(existing)) {
                return existing;
            }
        }
        RagChunkSet reusable = contentMapper.selectReusableChunkSet(
                job.getCourseId(), job.getMaterialId(), job.getVersionId(),
                sha, ChunkingProfileResolver.PARSER_VERSION, resolved.profile(),
                EmbeddingInputBuilder.EMBEDDING_INPUT_VERSION);
        if (chunkSetValid(reusable)) {
            bindChunkSet(job, leaseToken, reusable);
            return reusable;
        }
        return parseAndPersist(job, leaseToken, snapshot, resolved, deadline);
    }

    private boolean chunkSetMatches(RagChunkSet cs, Snapshot snapshot, String profile) {
        return cs != null
                && Objects.equals(cs.getCourseId(), snapshot.material().getCourseId())
                && Objects.equals(cs.getMaterialId(), snapshot.material().getId())
                && Objects.equals(cs.getVersionId(), snapshot.version().getId())
                && Objects.equals(cs.getSourceFileSha256(), snapshot.file().getSha256())
                && ChunkingProfileResolver.PARSER_VERSION.equals(cs.getParserVersion())
                && Objects.equals(cs.getChunkingProfile(), profile)
                && EmbeddingInputBuilder.EMBEDDING_INPUT_VERSION.equals(cs.getEmbeddingInputVersion());
    }

    private boolean chunkSetValid(RagChunkSet cs) {
        if (cs == null || cs.getId() == null || cs.getTotalChunks() == null || cs.getTotalChunks() <= 0) {
            return false;
        }
        return contentMapper.countChunksBySetId(cs.getId()) == cs.getTotalChunks();
    }

    private void bindChunkSet(IndexJob job, String leaseToken, RagChunkSet cs) {
        IndexJob fresh = currentRunning(job.getId(), leaseToken);
        int total = cs.getTotalChunks();
        int completed = 0;
        if (fresh.getVectorSpaceId() != null) {
            completed = (int) Math.min(total,
                    contentMapper.countEmbeddingsBySetAndSpace(cs.getId(), fresh.getVectorSpaceId()));
        }
        if (jobMapper.updateProgress(job.getId(), leaseToken, nowUtc(), null, cs.getId(), total,
                completed, IndexJobStage.EMBEDDING.name()) != 1) {
            throw new LeaseLostException();
        }
    }

    private RagChunkSet parseAndPersist(IndexJob job,
                                        String leaseToken,
                                        Snapshot snapshot,
                                        ChunkingProfileResolver.ResolvedChunking resolved,
                                        LocalDateTime deadline) {
        if (!updateStage(job.getId(), leaseToken, IndexJobStage.PARSING)) {
            throw new LeaseLostException();
        }
        ensureAlive(job.getId(), leaseToken, deadline);
        byte[] content;
        try {
            content = Files.readAllBytes(snapshot.filePath());
        } catch (IOException | SecurityException ex) {
            stopTerminal(job.getId(), leaseToken, "MATERIAL_ORIGINAL_MISSING");
            throw new IllegalStateException("unreachable");
        }
        ParsedMaterial parsed;
        try {
            ParseLimits limits = ParseLimits.builder().chunk(resolved.limits()).build();
            parsed = parser.parse(ParseInput.of(snapshot.version().getOriginalFileName(), content), limits);
        } catch (MaterialParseException ex) {
            String code = ex.failureCode() == null ? "CORRUPTED" : ex.failureCode().name();
            stopTerminal(job.getId(), leaseToken, code);
            throw new IllegalStateException("unreachable");
        } catch (RuntimeException ex) {
            stopTerminal(job.getId(), leaseToken, "CORRUPTED");
            throw new IllegalStateException("unreachable");
        }
        LocalDateTime afterParseNow = nowUtc();
        if (afterParseNow.isAfter(deadline)) {
            stopTerminal(job.getId(), leaseToken, "INDEX_BUDGET_EXCEEDED");
        }
        if (parsed.chunks().isEmpty()) {
            stopTerminal(job.getId(), leaseToken, "NO_EXTRACTABLE_TEXT");
        }
        ensureAlive(job.getId(), leaseToken, deadline);

        String coverageJson = previewCodec.writeCoverage(parsed);
        String warningsJson = previewCodec.writeWarnings(parsed);
        String officeJson = previewCodec.writeOfficeSignals(parsed);
        String previewJson = previewCodec.writePreview(parsed);

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            RagChunkSet created = tx.execute(status -> {
                LocalDateTime now = nowUtc();
                RagChunkSet cs = new RagChunkSet();
                cs.setCourseId(job.getCourseId());
                cs.setMaterialId(job.getMaterialId());
                cs.setVersionId(job.getVersionId());
                cs.setSourceFileSha256(snapshot.file().getSha256());
                cs.setParserVersion(ChunkingProfileResolver.PARSER_VERSION);
                cs.setChunkingProfile(resolved.profile());
                cs.setEmbeddingInputVersion(EmbeddingInputBuilder.EMBEDDING_INPUT_VERSION);
                cs.setTotalChunks(parsed.chunks().size());
                cs.setCoverage(coverageJson);
                cs.setWarnings(warningsJson);
                cs.setOfficeSignals(officeJson);
                cs.setPreview(previewJson);
                cs.setActive(false);
                cs.setCreator(ACTOR);
                cs.setCreateTime(now);
                cs.setUpdater(ACTOR);
                cs.setUpdateTime(now);
                contentMapper.insertChunkSet(cs);
                List<RagDocumentChunk> rows = new ArrayList<>(parsed.chunks().size());
                for (DocumentChunk chunk : parsed.chunks()) {
                    RagDocumentChunk row = new RagDocumentChunk();
                    row.setCourseId(job.getCourseId());
                    row.setMaterialId(job.getMaterialId());
                    row.setVersionId(job.getVersionId());
                    row.setChunkSetId(cs.getId());
                    row.setChunkIndex(chunk.chunkIndex());
                    row.setUnitIndex(chunk.unitIndex());
                    row.setContent(chunk.content());
                    row.setStartOffset(chunk.startOffset());
                    row.setEndOffset(chunk.endOffset());
                    row.setDisplayLocation(truncate(chunk.displayLocation(), 512));
                    row.setLocation(previewCodec.writeLocation(chunk.location()));
                    row.setContextPrefix(chunk.contextPrefix() == null ? "" : chunk.contextPrefix());
                    row.setCreateTime(now);
                    rows.add(row);
                }
                contentMapper.insertChunks(rows);
                int completed = 0;
                IndexJob fresh = currentRunning(job.getId(), leaseToken);
                if (fresh.getVectorSpaceId() != null) {
                    completed = (int) Math.min(cs.getTotalChunks(),
                            contentMapper.countEmbeddingsBySetAndSpace(cs.getId(), fresh.getVectorSpaceId()));
                }
                if (jobMapper.updateProgress(job.getId(), leaseToken, now, null, cs.getId(),
                        cs.getTotalChunks(), completed, IndexJobStage.EMBEDDING.name()) != 1) {
                    throw new StaleLeaseException();
                }
                return cs;
            });
            if (created == null) {
                throw new IllegalStateException("chunk set insert returned null");
            }
            return created;
        } catch (StaleLeaseException ex) {
            throw new LeaseLostException();
        } catch (DuplicateKeyException ex) {
            RagChunkSet concurrent = contentMapper.selectReusableChunkSet(
                    job.getCourseId(), job.getMaterialId(), job.getVersionId(),
                    snapshot.file().getSha256(), ChunkingProfileResolver.PARSER_VERSION,
                    resolved.profile(), EmbeddingInputBuilder.EMBEDDING_INPUT_VERSION);
            if (!chunkSetValid(concurrent)) {
                throw ex;
            }
            bindChunkSet(job, leaseToken, concurrent);
            return concurrent;
        }
    }

    private void embedChunks(IndexJob job,
                             String leaseToken,
                             RagChunkSet chunkSet,
                             Long initialBoundSpaceId,
                             LocalDateTime deadline) {
        ensureAlive(job.getId(), leaseToken, deadline);
        ModelBinding binding;
        try {
            binding = resolveBinding(initialBoundSpaceId);
        } catch (BindingBlocked ex) {
            stopBlocked(job.getId(), leaseToken, "MODEL_UNAVAILABLE");
            throw new IllegalStateException("unreachable");
        } catch (BindingCancelled ex) {
            stopCancel(job.getId(), leaseToken, "VECTOR_SPACE_SWITCHED");
            throw new IllegalStateException("unreachable");
        } catch (BindingFatal ex) {
            stopTerminal(job.getId(), leaseToken, "CONFIG_UNSUPPORTED");
            throw new IllegalStateException("unreachable");
        }
        Long boundSpaceId = initialBoundSpaceId;
        if (boundSpaceId == null) {
            Long spaceId = binding.space().getId();
            int total = chunkSet.getTotalChunks();
            int completed = (int) Math.min(total,
                    contentMapper.countEmbeddingsBySetAndSpace(chunkSet.getId(), spaceId));
            if (jobMapper.updateProgress(job.getId(), leaseToken, nowUtc(), spaceId, chunkSet.getId(),
                    total, completed, IndexJobStage.EMBEDDING.name()) != 1) {
                throw new LeaseLostException();
            }
            boundSpaceId = spaceId;
        }
        if (!updateStage(job.getId(), leaseToken, IndexJobStage.EMBEDDING)) {
            throw new LeaseLostException();
        }
        int total = chunkSet.getTotalChunks();
        while (true) {
            ensureAlive(job.getId(), leaseToken, deadline);
            ModelBinding current;
            try {
                current = resolveBinding(boundSpaceId);
            } catch (BindingBlocked ex) {
                stopBlocked(job.getId(), leaseToken, "MODEL_UNAVAILABLE");
                throw new IllegalStateException("unreachable");
            } catch (BindingCancelled ex) {
                stopCancel(job.getId(), leaseToken, "VECTOR_SPACE_SWITCHED");
                throw new IllegalStateException("unreachable");
            } catch (BindingFatal ex) {
                stopTerminal(job.getId(), leaseToken, "CONFIG_UNSUPPORTED");
                throw new IllegalStateException("unreachable");
            }
            List<RagDocumentChunk> missing = contentMapper.selectChunksMissingEmbedding(
                    chunkSet.getId(), boundSpaceId);
            if (missing.isEmpty()) {
                break;
            }
            int limit = properties.getBatchSize();
            Integer maxBatch = current.active().getMaxBatchSize();
            if (maxBatch != null && maxBatch > 0) {
                limit = Math.min(limit, maxBatch);
            }
            List<RagDocumentChunk> batch = missing.subList(0, Math.min(limit, missing.size()));
            List<String> inputs = new ArrayList<>(batch.size());
            Integer maxInputLength = current.active().getMaxInputLength();
            for (RagDocumentChunk chunk : batch) {
                String input = EmbeddingInputBuilder.buildForModel(
                        chunk.getContextPrefix(), chunk.getContent(), maxInputLength);
                if (maxInputLength != null && !EmbeddingInputBuilder.fits(input, maxInputLength)) {
                    stopTerminal(job.getId(), leaseToken, "EMBEDDING_INPUT_TOO_LONG");
                }
                inputs.add(input);
            }
            int dimensions = current.active().getDimensions();
            Long expectedSpaceId = boundSpaceId;
            AiCallResult<EmbeddedBatch> result = callExecutor.execute(
                    AiModelType.EMBEDDING,
                    AiCallPurpose.EMBEDDING,
                    "rag-index-job:" + job.getId(),
                    null,
                    () -> modelRegistry.acquire(AiModelType.EMBEDDING),
                    lease -> embedBatch(lease, inputs, expectedSpaceId, dimensions));
            if (result.success() && result.value() != null) {
                writeEmbeddings(job, leaseToken, chunkSet, expectedSpaceId, dimensions,
                        batch, result.value().literals(), total);
            } else {
                handleCallFailure(job, leaseToken, boundSpaceId, result.failureCategory());
            }
        }
        long embeddedCount = contentMapper.countEmbeddingsBySetAndSpace(chunkSet.getId(), boundSpaceId);
        if (embeddedCount != total) {
            stopTerminal(job.getId(), leaseToken, "INCOMPLETE_EMBEDDING");
        }
    }

    private ModelBinding resolveBinding(Long boundSpaceId) {
        AiRuntimeControl control = runtimeControlMapper.selectControl();
        if (control == null || Boolean.TRUE.equals(control.getGlobalDisabled())) {
            throw new BindingBlocked();
        }
        AiModelConfigVersion active = aiVersionMapper.selectActiveByModelType(AiModelType.EMBEDDING.name());
        if (active == null || active.getEmbeddingSpaceId() == null) {
            throw new BindingBlocked();
        }
        if (!VectorLiteralValidator.validDimensions(active.getDimensions())
                || !EmbeddingInputBuilder.EMBEDDING_INPUT_VERSION.equals(active.getInputProcessingVersion())) {
            throw new BindingFatal();
        }
        AiEmbeddingSpace space = spaceMapper.selectSpaceById(active.getEmbeddingSpaceId());
        if (space == null || space.getRetiredAt() != null
                || !Objects.equals(space.getDimensions(), active.getDimensions())
                || !Objects.equals(space.getInputProcessingVersion(), active.getInputProcessingVersion())) {
            throw new BindingFatal();
        }
        if (boundSpaceId != null && !boundSpaceId.equals(space.getId())) {
            throw new BindingCancelled();
        }
        return new ModelBinding(active, space);
    }

    private AiCallOutput<EmbeddedBatch> embedBatch(ModelLease lease,
                                                   List<String> inputs,
                                                   long expectedSpaceId,
                                                   int expectedDimensions) {
        if (lease.versionSnapshot() == null
                || !Objects.equals(lease.versionSnapshot().getEmbeddingSpaceId(), expectedSpaceId)) {
            throw new AiCallCancelledException();
        }
        EmbeddingResponse response = lease.embeddingModel().embedForResponse(inputs);
        if (response == null || response.getResults() == null
                || response.getResults().size() != inputs.size()) {
            throw new AiMalformedResponseException();
        }
        List<String> literals = new ArrayList<>(inputs.size());
        for (var item : response.getResults()) {
            if (item == null || item.getOutput() == null || item.getOutput().length == 0) {
                throw new AiMalformedResponseException();
            }
            float[] vector = item.getOutput();
            if (vector.length != expectedDimensions) {
                throw new AiDimensionMismatchException();
            }
            try {
                literals.add(VectorLiteralValidator.validateAndFormat(vector, expectedDimensions));
            } catch (IllegalArgumentException ex) {
                throw new AiMalformedResponseException();
            }
        }
        Integer inputTokens = null;
        Integer outputTokens = null;
        Integer totalTokens = null;
        if (response.getMetadata() != null) {
            Usage usage = response.getMetadata().getUsage();
            if (usage != null) {
                inputTokens = tokenOrNull(usage.getPromptTokens());
                outputTokens = tokenOrNull(usage.getCompletionTokens());
                totalTokens = tokenOrNull(usage.getTotalTokens());
            }
        }
        return AiCallOutput.withUsage(new EmbeddedBatch(List.copyOf(literals)),
                inputTokens, outputTokens, totalTokens);
    }

    private void writeEmbeddings(IndexJob job,
                                 String leaseToken,
                                 RagChunkSet chunkSet,
                                 Long spaceId,
                                 int dimensions,
                                 List<RagDocumentChunk> batch,
                                 List<String> literals,
                                 int total) {
        if (literals == null || literals.size() != batch.size()) {
            stopTerminal(job.getId(), leaseToken, "INCOMPLETE_EMBEDDING");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            tx.executeWithoutResult(status -> {
                IndexJob fresh = jobMapper.selectByIdForUpdate(job.getId());
                if (fresh == null || !"RUNNING".equals(fresh.getStatus())
                        || !Objects.equals(leaseToken, fresh.getLeaseToken())
                        || !Objects.equals(spaceId, fresh.getVectorSpaceId())) {
                    throw new StaleLeaseException();
                }
                AiRuntimeControl control = runtimeControlMapper.selectControl();
                if (control == null || Boolean.TRUE.equals(control.getGlobalDisabled())) {
                    throw new ModelUnavailableDuringWrite();
                }
                AiModelConfigVersion active = aiVersionMapper.selectActiveByModelType(AiModelType.EMBEDDING.name());
                if (active == null || active.getEmbeddingSpaceId() == null) {
                    throw new ModelUnavailableDuringWrite();
                }
                if (!Objects.equals(active.getEmbeddingSpaceId(), spaceId)) {
                    throw new SpaceChangedDuringWrite();
                }
                if (!VectorLiteralValidator.validDimensions(active.getDimensions())
                        || !EmbeddingInputBuilder.EMBEDDING_INPUT_VERSION.equals(active.getInputProcessingVersion())
                        || !Objects.equals(active.getDimensions(), dimensions)) {
                    throw new ConfigChangedDuringWrite();
                }
                LocalDateTime now = nowUtc();
                List<RagChunkEmbedding> rows = new ArrayList<>(batch.size());
                for (int i = 0; i < batch.size(); i++) {
                    RagDocumentChunk chunk = batch.get(i);
                    RagChunkEmbedding row = new RagChunkEmbedding();
                    row.setCourseId(job.getCourseId());
                    row.setMaterialId(job.getMaterialId());
                    row.setVersionId(job.getVersionId());
                    row.setChunkSetId(chunkSet.getId());
                    row.setChunkId(chunk.getId());
                    row.setSpaceId(spaceId);
                    row.setDimensions(dimensions);
                    row.setEmbeddingLiteral(literals.get(i));
                    row.setCreateTime(now);
                    rows.add(row);
                }
                contentMapper.insertEmbeddings(rows);
                long count = contentMapper.countEmbeddingsBySetAndSpace(chunkSet.getId(), spaceId);
                int completed = (int) Math.min(total, count);
                if (jobMapper.updateProgress(job.getId(), leaseToken, now, spaceId, chunkSet.getId(),
                        total, completed, IndexJobStage.EMBEDDING.name()) != 1) {
                    throw new StaleLeaseException();
                }
            });
        } catch (StaleLeaseException ex) {
            throw new LeaseLostException();
        } catch (ModelUnavailableDuringWrite ex) {
            stopBlocked(job.getId(), leaseToken, "MODEL_UNAVAILABLE");
        } catch (SpaceChangedDuringWrite ex) {
            stopCancel(job.getId(), leaseToken, "VECTOR_SPACE_SWITCHED");
        } catch (ConfigChangedDuringWrite ex) {
            stopTerminal(job.getId(), leaseToken, "CONFIG_UNSUPPORTED");
        }
    }

    private void handleCallFailure(IndexJob job, String leaseToken, Long boundSpaceId,
                                   AiFailureCategory rawCategory) {
        AiFailureCategory category = rawCategory == null ? AiFailureCategory.UNKNOWN : rawCategory;
        if (category == AiFailureCategory.CANCELLED) {
            try {
                resolveBinding(boundSpaceId);
                // 仍可用但调用被取消（例如配置切换/停用竞争）：按模型暂不可用阻塞，不消耗重试
                stopBlocked(job.getId(), leaseToken, "MODEL_UNAVAILABLE");
            } catch (BindingBlocked ex) {
                stopBlocked(job.getId(), leaseToken, "MODEL_UNAVAILABLE");
            } catch (BindingCancelled ex) {
                stopCancel(job.getId(), leaseToken, "VECTOR_SPACE_SWITCHED");
            } catch (BindingFatal ex) {
                stopTerminal(job.getId(), leaseToken, "CONFIG_UNSUPPORTED");
            }
            throw new IllegalStateException("unreachable");
        }
        if (category == AiFailureCategory.DIMENSION_MISMATCH) {
            stopTerminal(job.getId(), leaseToken, "DIMENSION_MISMATCH");
        }
        IndexJob fresh = currentRunning(job.getId(), leaseToken);
        int retryCount = fresh.getRetryCount() == null ? 0 : fresh.getRetryCount();
        int maxRetries = properties.effectiveMaxRetries(fresh.getMaxRetries());
        IndexRetryPolicy.Decision decision = IndexRetryPolicy.decide(
                category, retryCount, maxRetries, properties.getRetryDelays());
        switch (decision.outcome()) {
            case RETRY -> {
                LocalDateTime now = nowUtc();
                LocalDateTime next = now.plus(decision.retryDelay());
                int updated = jobMapper.markRetryWait(job.getId(), leaseToken, now, next,
                        retryCount + 1, decision.failureCode(), decision.reason());
                if (updated != 1) {
                    throw new LeaseLostException();
                }
                stateMapper.markVersionPending(fresh.getVersionId(), ACTOR, now);
                throw new StopExecution("RETRY_WAIT");
            }
            case BLOCKED -> stopBlocked(job.getId(), leaseToken, decision.failureCode());
            case FAILED -> stopTerminal(job.getId(), leaseToken, decision.failureCode());
        }
    }

    private IndexJob ensureAlive(Long jobId, String leaseToken, LocalDateTime deadline) {
        LocalDateTime now = nowUtc();
        IndexJob fresh = jobMapper.selectById(jobId);
        if (fresh == null || !"RUNNING".equals(fresh.getStatus())
                || !Objects.equals(leaseToken, fresh.getLeaseToken())) {
            throw new LeaseLostException();
        }
        if (fresh.getLeaseExpiresAt() == null || !fresh.getLeaseExpiresAt().isAfter(now)) {
            throw new LeaseLostException();
        }
        if (deadline != null && now.isAfter(deadline)) {
            stopTerminal(jobId, leaseToken, "INDEX_BUDGET_EXCEEDED");
        }
        return fresh;
    }

    private IndexJob currentRunning(Long jobId, String leaseToken) {
        IndexJob fresh = jobMapper.selectById(jobId);
        if (fresh == null || !"RUNNING".equals(fresh.getStatus())
                || !Objects.equals(leaseToken, fresh.getLeaseToken())) {
            throw new LeaseLostException();
        }
        return fresh;
    }

    private boolean updateStage(Long jobId, String leaseToken, IndexJobStage stage) {
        return jobMapper.updateStage(jobId, leaseToken, nowUtc(), stage.name()) == 1;
    }

    private void stopTerminal(Long jobId, String leaseToken, String code) {
        throw new StopExecution(failTerminal(jobId, leaseToken, code));
    }

    private void stopBlocked(Long jobId, String leaseToken, String code) {
        throw new StopExecution(blockJob(jobId, leaseToken, code));
    }

    private void stopCancel(Long jobId, String leaseToken, String code) {
        throw new StopExecution(cancelJob(jobId, leaseToken, code));
    }

    private String failTerminal(Long jobId, String leaseToken, String code) {
        String normalized = IndexFailureMessages.normalizeCode(code);
        String reason = IndexFailureMessages.reasonFor(normalized);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            tx.executeWithoutResult(status -> {
                IndexJob latest = jobMapper.selectById(jobId);
                if (latest == null || !"RUNNING".equals(latest.getStatus())
                        || !Objects.equals(leaseToken, latest.getLeaseToken())) {
                    throw new StaleLeaseException();
                }
                LocalDateTime now = nowUtc();
                stateMapper.markVersionFailed(latest.getCourseId(), latest.getMaterialId(), latest.getVersionId(),
                        normalized, reason, ACTOR, now);
                if (latest.getVectorSpaceId() != null) {
                    stateMapper.markTargetFailed(latest.getCourseId(), latest.getVectorSpaceId(),
                            latest.getVersionId(), normalized, reason, ACTOR, now);
                }
                if (jobMapper.markFailed(jobId, leaseToken, now, normalized, reason) != 1) {
                    throw new StaleLeaseException();
                }
            });
            return "FAILED";
        } catch (StaleLeaseException ex) {
            return "STALE";
        }
    }

    private String blockJob(Long jobId, String leaseToken, String code) {
        String normalized = IndexFailureMessages.normalizeCode(code);
        String reason = IndexFailureMessages.reasonFor(normalized);
        LocalDateTime now = nowUtc();
        LocalDateTime next = now.plus(properties.getBlockedRecheck());
        int updated = jobMapper.markBlocked(jobId, leaseToken, now, next, normalized, reason);
        if (updated == 1) {
            markVersionPending(jobId, now);
            return "BLOCKED";
        }
        return "STALE";
    }

    private String cancelJob(Long jobId, String leaseToken, String code) {
        LocalDateTime now = nowUtc();
        int updated = jobMapper.markCancelledByLease(jobId, leaseToken, now, code);
        if (updated == 1) {
            markVersionPending(jobId, now);
            return "CANCELLED";
        }
        return "STALE";
    }

    private void markVersionPending(Long jobId, LocalDateTime now) {
        IndexJob latest = jobMapper.selectById(jobId);
        if (latest != null && latest.getVersionId() != null) {
            stateMapper.markVersionPending(latest.getVersionId(), ACTOR, now);
        }
    }

    private static Integer tokenOrNull(Integer value) {
        return value != null && value >= 0 ? value : null;
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
