package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.service.monitoring.AiDimensionMismatchException;
import cn.learnloop.system.ai.service.monitoring.AiMalformedResponseException;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;

/**
 * 草稿版本连通性测试：固定非教学探针，超时 10s、0 重试，不影响生效版本调用。
 * <p>Chat 验证非空文本并按配置验证流式；Embedding 验证有限数值且实测维度等于配置维度。</p>
 */
@Component
public class AiConnectivityTester {

    public static final int PROBE_TIMEOUT_MS = 10_000;
    public static final int PROBE_MAX_RETRIES = 0;
    public static final String PROBE_TEXT = "LearnLoop connectivity probe";

    private static final String PROBE_TASK_REF = "connectivity-probe";
    private static final int MAX_OBSERVED_MODEL_LENGTH = 128;

    private final DynamicAiModelRegistry registry;
    private final AiCallExecutor callExecutor;

    public AiConnectivityTester(DynamicAiModelRegistry registry, AiCallExecutor callExecutor) {
        this.registry = registry;
        this.callExecutor = callExecutor;
    }

    public ProbeResult probe(AiModelConfigVersion version) {
        AiModelType modelType = AiModelType.fromCode(version.getModelType());
        if (modelType == null) {
            return ProbeResult.failure(AiFailureCategory.MODEL_UNAVAILABLE, 0L, 0, null, null, null, null);
        }
        AiCallResult<ProbeValue> result = callExecutor.execute(
                modelType,
                AiCallPurpose.ADMIN_CONNECTIVITY_TEST,
                PROBE_TASK_REF,
                null,
                () -> registry.acquireEphemeral(version, PROBE_TIMEOUT_MS, PROBE_MAX_RETRIES),
                lease -> modelType == AiModelType.CHAT ? chatProbe(version, lease) : embeddingProbe(version, lease)
        );
        if (result.success() && result.value() != null) {
            ProbeValue value = result.value();
            return new ProbeResult(true, null, result.durationMs(), value.observedModel(),
                    value.observedDimensions(), result.retryCount(), result.httpStatus(), result.traceId());
        }
        AiFailureCategory category = result.failureCategory() == null ? AiFailureCategory.UNKNOWN : result.failureCategory();
        return new ProbeResult(false, category, result.durationMs(), null, null,
                result.retryCount(), result.httpStatus(), result.traceId());
    }

    private AiCallOutput<ProbeValue> chatProbe(AiModelConfigVersion version, ModelLease lease) {
        boolean streaming = Boolean.TRUE.equals(version.getStreamEnabled());
        ChatResponse response;
        if (streaming) {
            Flux<ChatResponse> flux = lease.chatModel().stream(new Prompt(PROBE_TEXT));
            response = flux.filter(this::hasNonBlankText)
                    .next()
                    .block(Duration.ofMillis(PROBE_TIMEOUT_MS + 2_000L));
        } else {
            response = lease.chatModel().call(new Prompt(PROBE_TEXT));
        }
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            throw new AiMalformedResponseException();
        }
        String text = response.getResult().getOutput().getText();
        if (text == null || text.isBlank()) {
            throw new AiMalformedResponseException();
        }
        String observedModel = null;
        Integer inputTokens = null;
        Integer outputTokens = null;
        Integer totalTokens = null;
        if (response.getMetadata() != null) {
            observedModel = response.getMetadata().getModel();
            Usage usage = response.getMetadata().getUsage();
            if (usage != null) {
                inputTokens = tokenOrNull(usage.getPromptTokens());
                outputTokens = tokenOrNull(usage.getCompletionTokens());
                totalTokens = tokenOrNull(usage.getTotalTokens());
            }
        }
        if (observedModel == null || observedModel.isBlank()) {
            observedModel = version.getModelName();
        }
        ProbeValue value = new ProbeValue(truncateObservedModel(observedModel), null);
        return new AiCallOutput<>(value, inputTokens, outputTokens, totalTokens);
    }

    private AiCallOutput<ProbeValue> embeddingProbe(AiModelConfigVersion version, ModelLease lease) {
        EmbeddingResponse response = lease.embeddingModel().embedForResponse(List.of(PROBE_TEXT));
        if (response == null || response.getResults() == null || response.getResults().isEmpty()
                || response.getResults().get(0) == null || response.getResults().get(0).getOutput() == null) {
            throw new AiMalformedResponseException();
        }
        float[] vector = response.getResults().get(0).getOutput();
        if (vector.length == 0) {
            throw new AiMalformedResponseException();
        }
        for (float v : vector) {
            if (!Float.isFinite(v)) {
                throw new AiMalformedResponseException();
            }
        }
        Integer expectedDimensions = version.getDimensions();
        if (expectedDimensions == null || vector.length != expectedDimensions) {
            throw new AiDimensionMismatchException();
        }
        String observedModel = null;
        Integer inputTokens = null;
        Integer outputTokens = null;
        Integer totalTokens = null;
        if (response.getMetadata() != null) {
            observedModel = response.getMetadata().getModel();
            Usage usage = response.getMetadata().getUsage();
            if (usage != null) {
                inputTokens = tokenOrNull(usage.getPromptTokens());
                outputTokens = tokenOrNull(usage.getCompletionTokens());
                totalTokens = tokenOrNull(usage.getTotalTokens());
            }
        }
        if (observedModel == null || observedModel.isBlank()) {
            observedModel = version.getModelName();
        }
        ProbeValue value = new ProbeValue(truncateObservedModel(observedModel), vector.length);
        return new AiCallOutput<>(value, inputTokens, outputTokens, totalTokens);
    }

    private boolean hasNonBlankText(ChatResponse response) {
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null) {
            return false;
        }
        String text = response.getResult().getOutput().getText();
        return text != null && !text.isBlank();
    }

    private static Integer tokenOrNull(Integer tokens) {
        return tokens == null || tokens < 0 ? null : tokens;
    }

    private static String truncateObservedModel(String model) {
        String trimmed = model.strip();
        if (trimmed.isEmpty()) {
            return "unknown";
        }
        return trimmed.length() > MAX_OBSERVED_MODEL_LENGTH ? trimmed.substring(0, MAX_OBSERVED_MODEL_LENGTH) : trimmed;
    }

    private record ProbeValue(String observedModel, Integer observedDimensions) {
    }

    public record ProbeResult(boolean success,
                              AiFailureCategory failureCategory,
                              long durationMs,
                              String observedModel,
                              Integer observedDimensions,
                              int retryCount,
                              Integer httpStatus,
                              String traceId) {

        static ProbeResult failure(AiFailureCategory category, long durationMs, int retryCount,
                                   Integer httpStatus, String observedModel, Integer observedDimensions,
                                   String traceId) {
            return new ProbeResult(false, category, durationMs, observedModel, observedDimensions,
                    retryCount, httpStatus, traceId);
        }
    }
}
