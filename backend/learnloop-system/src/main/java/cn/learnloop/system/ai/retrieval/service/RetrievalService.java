package cn.learnloop.system.ai.retrieval.service;

import cn.learnloop.system.ai.domain.entity.AiEmbeddingSpace;
import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.entity.AiRuntimeControl;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.indexing.domain.entity.RagCourseIndexState;
import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import cn.learnloop.system.ai.indexing.support.EmbeddingInputBuilder;
import cn.learnloop.system.ai.indexing.support.VectorLiteralValidator;
import cn.learnloop.system.ai.mapper.AiEmbeddingSpaceMapper;
import cn.learnloop.system.ai.mapper.AiModelConfigVersionMapper;
import cn.learnloop.system.ai.mapper.AiRuntimeControlMapper;
import cn.learnloop.system.ai.qa.config.QaProperties;
import cn.learnloop.system.ai.qa.service.QaAccessGuard;
import cn.learnloop.system.ai.retrieval.domain.RetrievalOutcome;
import cn.learnloop.system.ai.retrieval.domain.RetrievalPrincipal;
import cn.learnloop.system.ai.retrieval.domain.RetrievalRequest;
import cn.learnloop.system.ai.retrieval.domain.RetrievalScope;
import cn.learnloop.system.ai.retrieval.domain.vo.RetrievedChunk;
import cn.learnloop.system.ai.retrieval.mapper.RetrievalMapper;
import cn.learnloop.system.ai.service.model.AiCallCancelledException;
import cn.learnloop.system.ai.service.model.AiCallControl;
import cn.learnloop.system.ai.service.model.AiCallExecutor;
import cn.learnloop.system.ai.service.model.AiCallOutput;
import cn.learnloop.system.ai.service.model.AiCallResult;
import cn.learnloop.system.ai.service.model.DynamicAiModelRegistry;
import cn.learnloop.system.ai.service.model.ModelLease;
import cn.learnloop.system.ai.service.monitoring.AiDimensionMismatchException;
import cn.learnloop.system.ai.service.monitoring.AiMalformedResponseException;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.mapper.SysUserMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.stereotype.Service;

import java.time.Duration;

import java.util.List;
import java.util.Objects;

/**
 * 课程级授权检索服务（M3-E07）：先校验成员/可见性/范围，再确认活动向量空间和索引就绪，
 * 调用 Embedding 后执行带 course_id 与全部授权过滤的 pgvector 精确检索，绝不吞掉技术故障。
 */
@Service
@RequiredArgsConstructor
public class RetrievalService {

    private final RetrievalMapper retrievalMapper;
    private final CourseMapper courseMapper;
    private final CourseMemberMapper courseMemberMapper;
    private final SysUserMapper sysUserMapper;
    private final IndexStateMapper indexStateMapper;
    private final AiRuntimeControlMapper runtimeControlMapper;
    private final AiModelConfigVersionMapper versionMapper;
    private final AiEmbeddingSpaceMapper spaceMapper;
    private final DynamicAiModelRegistry modelRegistry;
    private final AiCallExecutor callExecutor;
    private final QaProperties properties;

    public RetrievalOutcome retrieve(RetrievalRequest request,
                                     AiCallPurpose purpose,
                                     AiCallControl control) {
        return retrieve(request, purpose, control, "qa-retrieval");
    }

    public RetrievalOutcome retrieve(RetrievalRequest request,
                                     AiCallPurpose purpose,
                                     AiCallControl control,
                                     String taskRef) {
        long startNanos = System.nanoTime();
        RetrievalPrincipal principal = request.principal();
        RetrievalScope scope = request.scope();
        String queryText = request.queryText() == null ? "" : request.queryText().strip();
        double threshold = properties.getDefaultThreshold();
        if (queryText.isEmpty()) {
            return RetrievalOutcome.of(RetrievalOutcome.Status.NO_AVAILABLE_MATERIAL, threshold, elapsedMs(startNanos), queryText);
        }
        if (!isPrincipalActive(principal)) {
            return RetrievalOutcome.of(RetrievalOutcome.Status.ACCESS_DENIED, threshold, elapsedMs(startNanos), queryText);
        }
        String scopeType = scope.type().name();
        List<Long> materialIds = scope.materialIds();
        Long knowledgePointId = scope.knowledgePointId();
        RagCourseIndexState courseState = indexStateMapper.selectCourseState(principal.courseId());
        if (courseState != null && "REBUILD_REQUIRED".equals(courseState.getState())) {
            return RetrievalOutcome.of(RetrievalOutcome.Status.INDEX_REBUILD_REQUIRED, threshold, elapsedMs(startNanos), queryText);
        }
        AiRuntimeControl controlRow = runtimeControlMapper.selectControl();
        if (controlRow == null || Boolean.TRUE.equals(controlRow.getGlobalDisabled())) {
            return RetrievalOutcome.of(RetrievalOutcome.Status.MODEL_UNAVAILABLE, threshold, elapsedMs(startNanos), queryText);
        }
        AiModelConfigVersion embedding = versionMapper.selectActiveByModelType(AiModelType.EMBEDDING.name());
        if (embedding == null
                || embedding.getEmbeddingSpaceId() == null
                || !VectorLiteralValidator.validDimensions(embedding.getDimensions())
                || !EmbeddingInputBuilder.EMBEDDING_INPUT_VERSION.equals(embedding.getInputProcessingVersion())) {
            return RetrievalOutcome.of(RetrievalOutcome.Status.MODEL_UNAVAILABLE, threshold, elapsedMs(startNanos), queryText);
        }
        AiEmbeddingSpace space = spaceMapper.selectSpaceById(embedding.getEmbeddingSpaceId());
        if (space == null || space.getRetiredAt() != null
                || !Objects.equals(space.getDimensions(), embedding.getDimensions())
                || !Objects.equals(space.getInputProcessingVersion(), embedding.getInputProcessingVersion())) {
            return RetrievalOutcome.of(RetrievalOutcome.Status.MODEL_UNAVAILABLE, threshold, elapsedMs(startNanos), queryText);
        }
        String audienceRole = request.audienceRole() == null
                ? principal.memberRole() : request.audienceRole();
        long accessibleMaterials = retrievalMapper.countAccessibleScopeMaterials(
                principal.courseId(), principal.userId(), principal.memberRole(), audienceRole,
                scopeType, materialIds, knowledgePointId);
        if (accessibleMaterials <= 0) {
            return RetrievalOutcome.of(RetrievalOutcome.Status.NO_AVAILABLE_MATERIAL, threshold, elapsedMs(startNanos), queryText);
        }
        long readyChunks = retrievalMapper.countReadyChunks(
                principal.courseId(), principal.userId(), principal.memberRole(), audienceRole,
                scopeType, materialIds, knowledgePointId, space.getId(), embedding.getDimensions());
        if (readyChunks <= 0) {
            return RetrievalOutcome.of(RetrievalOutcome.Status.INDEX_NOT_READY, threshold, elapsedMs(startNanos), queryText);
        }
        String embeddingText = clipForEmbedding(queryText, embedding.getMaxInputLength());
        if (embeddingText.isBlank()) {
            return RetrievalOutcome.of(RetrievalOutcome.Status.NO_AVAILABLE_MATERIAL, threshold, elapsedMs(startNanos), queryText);
        }
        final long expectedSpaceId = space.getId();
        final int expectedDimensions = embedding.getDimensions();
        final long expectedVersionId = embedding.getId();
        final String retrievalText = queryText;
        AiCallResult<float[]> result = callExecutor.execute(
                AiModelType.EMBEDDING,
                purpose,
                taskRef,
                request.turnRef(),
                () -> modelRegistry.acquire(AiModelType.EMBEDDING),
                lease -> embed(lease, embeddingText, expectedSpaceId, expectedDimensions, expectedVersionId, control),
                control
        );
        long durationMs = elapsedMs(startNanos);
        if (!result.success()) {
            AiFailureCategory category = result.failureCategory() == null
                    ? AiFailureCategory.UNKNOWN : result.failureCategory();
            if (category == AiFailureCategory.CANCELLED) {
                if (control != null && control.isCancelled()) {
                    return new RetrievalOutcome(RetrievalOutcome.Status.FAILED, List.of(), threshold,
                            null, durationMs, AiFailureCategory.CANCELLED, space.getId(),
                            embedding.getDimensions(), embedding.getConfigId(), embedding.getId(), retrievalText);
                }
                if (!isEmbeddingAvailable(expectedSpaceId, expectedVersionId)) {
                    return new RetrievalOutcome(RetrievalOutcome.Status.MODEL_UNAVAILABLE, List.of(), threshold,
                            null, durationMs, category, space.getId(), embedding.getDimensions(),
                            embedding.getConfigId(), embedding.getId(), retrievalText);
                }
                return new RetrievalOutcome(RetrievalOutcome.Status.FAILED, List.of(), threshold,
                        null, durationMs, category, space.getId(), embedding.getDimensions(),
                        embedding.getConfigId(), embedding.getId(), retrievalText);
            }
            if (category == AiFailureCategory.MODEL_UNAVAILABLE
                    || category == AiFailureCategory.CREDENTIAL_UNAVAILABLE) {
                return new RetrievalOutcome(RetrievalOutcome.Status.MODEL_UNAVAILABLE, List.of(), threshold,
                        null, durationMs, category, space.getId(), embedding.getDimensions(),
                        embedding.getConfigId(), embedding.getId(), retrievalText);
            }
            return new RetrievalOutcome(RetrievalOutcome.Status.FAILED, List.of(), threshold,
                    null, durationMs, category, space.getId(), embedding.getDimensions(),
                    embedding.getConfigId(), embedding.getId(), retrievalText);
        }
        float[] vector = result.value();
        String vectorLiteral;
        try {
            vectorLiteral = VectorLiteralValidator.validateAndFormat(vector, expectedDimensions);
        } catch (IllegalArgumentException ex) {
            return new RetrievalOutcome(RetrievalOutcome.Status.FAILED, List.of(), threshold,
                    null, elapsedMs(startNanos), AiFailureCategory.DIMENSION_MISMATCH, space.getId(),
                    embedding.getDimensions(), embedding.getConfigId(), embedding.getId(), retrievalText);
        }
        RagCourseIndexState currentState = indexStateMapper.selectCourseState(principal.courseId());
        if (currentState != null && "REBUILD_REQUIRED".equals(currentState.getState())) {
            return RetrievalOutcome.of(RetrievalOutcome.Status.INDEX_REBUILD_REQUIRED, threshold,
                    elapsedMs(startNanos), retrievalText);
        }
        if (!isEmbeddingAvailable(expectedSpaceId, expectedVersionId)) {
            RetrievalOutcome.Status status = isEmbeddingSpaceSwitched(expectedSpaceId)
                    ? RetrievalOutcome.Status.INDEX_REBUILD_REQUIRED
                    : RetrievalOutcome.Status.MODEL_UNAVAILABLE;
            return RetrievalOutcome.of(status, threshold, elapsedMs(startNanos), retrievalText);
        }
        List<RetrievedChunk> candidates = retrievalMapper.searchTopK(
                principal.courseId(), principal.userId(), principal.memberRole(), audienceRole,
                scopeType, materialIds, knowledgePointId, space.getId(), expectedDimensions,
                vectorLiteral, Math.max(1, properties.getRetrievalTopK()));
        Double topSimilarity = candidates.stream()
                .map(RetrievedChunk::getSimilarity)
                .filter(Objects::nonNull)
                .max(Double::compareTo)
                .orElse(null);
        return new RetrievalOutcome(RetrievalOutcome.Status.READY, candidates, threshold,
                topSimilarity, durationMs, null, space.getId(), expectedDimensions,
                embedding.getConfigId(), embedding.getId(), retrievalText);
    }

    public List<Long> authorizedChunkIds(RetrievalPrincipal principal,
                                         RetrievalScope scope,
                                         Long spaceId,
                                         Integer dimensions,
                                         List<Long> chunkIds) {
        return authorizedChunkIds(principal, scope, spaceId, dimensions, chunkIds, principal.memberRole());
    }

    public List<Long> authorizedChunkIds(RetrievalPrincipal principal,
                                         RetrievalScope scope,
                                         Long spaceId,
                                         Integer dimensions,
                                         List<Long> chunkIds,
                                         String audienceRole) {
        if (chunkIds == null || chunkIds.isEmpty()) {
            return List.of();
        }
        String effectiveAudience = audienceRole == null || audienceRole.isBlank()
                ? principal.memberRole() : audienceRole;
        return retrievalMapper.selectAuthorizedChunkIds(
                principal.courseId(), principal.userId(), principal.memberRole(), effectiveAudience,
                scope.type().name(), scope.materialIds(), scope.knowledgePointId(),
                spaceId, dimensions, chunkIds);
    }

    private boolean isPrincipalActive(RetrievalPrincipal principal) {
        if (principal == null || principal.courseId() == null || principal.userId() == null
                || principal.memberRole() == null) {
            return false;
        }
        SysUser user = sysUserMapper.selectById(principal.userId());
        if (user == null || Boolean.TRUE.equals(user.getDeleted())
                || !UserStatus.ENABLED.getCode().equals(user.getStatus())) {
            return false;
        }
        Course course = courseMapper.selectActiveById(principal.courseId());
        if (course == null || !QaAccessGuard.isCourseVisibleToRole(course, principal.memberRole())) {
            return false;
        }
        CourseMember member = courseMemberMapper.selectMember(principal.courseId(), principal.userId());
        return member != null
                && CourseMemberStatus.ACTIVE.name().equals(member.getMemberStatus())
                && principal.memberRole().equals(member.getMemberRole());
    }

    private boolean isEmbeddingAvailable(long expectedSpaceId, long expectedVersionId) {
        AiRuntimeControl control = runtimeControlMapper.selectControl();
        if (control == null || Boolean.TRUE.equals(control.getGlobalDisabled())) {
            return false;
        }
        AiModelConfigVersion active = versionMapper.selectActiveByModelType(AiModelType.EMBEDDING.name());
        if (active == null || !Objects.equals(active.getId(), expectedVersionId)
                || !Objects.equals(active.getEmbeddingSpaceId(), expectedSpaceId)) {
            return false;
        }
        AiEmbeddingSpace space = spaceMapper.selectSpaceById(expectedSpaceId);
        return space != null && space.getRetiredAt() == null;
    }

    private boolean isEmbeddingSpaceSwitched(long expectedSpaceId) {
        AiRuntimeControl control = runtimeControlMapper.selectControl();
        if (control == null || Boolean.TRUE.equals(control.getGlobalDisabled())) {
            return false;
        }
        AiModelConfigVersion active = versionMapper.selectActiveByModelType(AiModelType.EMBEDDING.name());
        return active != null
                && active.getEmbeddingSpaceId() != null
                && !Objects.equals(active.getEmbeddingSpaceId(), expectedSpaceId);
    }

    private AiCallOutput<float[]> embed(ModelLease lease,
                                        String input,
                                        long expectedSpaceId,
                                        int expectedDimensions,
                                        long expectedVersionId,
                                        AiCallControl control) {
        if (lease.versionId() != expectedVersionId
                || lease.versionSnapshot() == null
                || !Objects.equals(lease.versionSnapshot().getEmbeddingSpaceId(), expectedSpaceId)) {
            throw new AiCallCancelledException();
        }
        long remaining = control == null ? Long.MAX_VALUE : control.remainingMillis();
        if (remaining <= 0L) {
            throw new AiCallCancelledException();
        }
        long configured = lease.versionSnapshot().getTimeoutMs() != null && lease.versionSnapshot().getTimeoutMs() > 0
                ? lease.versionSnapshot().getTimeoutMs() : 60_000L;
        long timeoutMs = Math.max(1L, Math.min(configured, remaining));
        OpenAiEmbeddingOptions.Builder optionsBuilder = OpenAiEmbeddingOptions.builder()
                .model(lease.versionSnapshot().getModelName())
                .timeout(Duration.ofMillis(timeoutMs));
        if (Boolean.TRUE.equals(lease.versionSnapshot().getOutputDimensionsEnabled())) {
            optionsBuilder.dimensions(expectedDimensions);
        }
        EmbeddingResponse response = lease.embeddingModel().call(new EmbeddingRequest(List.of(input), optionsBuilder.build()));
        if (response == null || response.getResults() == null || response.getResults().size() != 1
                || response.getResults().get(0) == null || response.getResults().get(0).getOutput() == null) {
            throw new AiMalformedResponseException();
        }
        float[] vector = response.getResults().get(0).getOutput();
        if (vector.length != expectedDimensions) {
            throw new AiDimensionMismatchException();
        }
        for (float value : vector) {
            if (!Float.isFinite(value)) {
                throw new AiMalformedResponseException();
            }
        }
        Integer inputTokens = null;
        Integer outputTokens = null;
        Integer totalTokens = null;
        if (response.getMetadata() != null && response.getMetadata().getUsage() != null) {
            Usage usage = response.getMetadata().getUsage();
            inputTokens = tokenOrNull(usage.getPromptTokens());
            outputTokens = tokenOrNull(usage.getCompletionTokens());
            totalTokens = tokenOrNull(usage.getTotalTokens());
        }
        return AiCallOutput.withUsage(vector, inputTokens, outputTokens, totalTokens);
    }

    private static Integer tokenOrNull(Integer tokens) {
        return tokens == null || tokens < 0 ? null : tokens;
    }

    private static String clipForEmbedding(String text, Integer maxInputLength) {
        if (maxInputLength == null || maxInputLength <= 0 || text.length() <= maxInputLength) {
            return text;
        }
        int end = maxInputLength;
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
            end--;
        }
        return text.substring(0, end);
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }
}
