package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.domain.enums.AiTestStatus;
import com.openai.client.OpenAIClient;
import com.openai.client.OpenAIClientImpl;
import com.openai.core.ClientOptions;
import com.openai.core.LogLevel;
import com.openai.core.Timeout;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.document.MetadataMode;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.openai.OpenAiEmbeddingOptions;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * 依据版本快照构建受控的 Spring AI 模型客户端。
 * <p>直接构造 OpenAI SDK {@code OpenAIClientImpl}，不经过 {@code OpenAiSetup} 默认 HTTP 客户端，
 * 确保禁用重定向/代理、DNS 校验、无观测正文日志、超时与重试显式可控。</p>
 */
@Component
public class AiModelClientFactory {

    private static final String KEYLESS_PLACEHOLDER = "learnloop-keyless-placeholder";

    private final AiCredentialCipher credentialCipher;
    private final AiOutboundPolicy outboundPolicy;

    public AiModelClientFactory(AiCredentialCipher credentialCipher,
                                AiOutboundPolicy outboundPolicy) {
        this.credentialCipher = credentialCipher;
        this.outboundPolicy = outboundPolicy;
    }

    public AiModelClientInstance create(AiModelConfigVersion version, boolean ephemeral) {
        return create(version, ephemeral, null, null);
    }

    /**
     * @param timeoutOverrideMs 非空时覆盖版本超时（连通性测试固定 10s）
     * @param maxRetriesOverride 非空时覆盖版本重试（连通性测试固定 0）
     */
    public AiModelClientInstance create(AiModelConfigVersion version,
                                        boolean ephemeral,
                                        Integer timeoutOverrideMs,
                                        Integer maxRetriesOverride) {
        if (version == null || version.getConfigId() == null || version.getId() == null || version.getVersionNo() == null) {
            throw new AiCredentialUnavailableException();
        }
        String modelTypeCode = version.getModelType();
        AiModelType modelType = AiModelType.fromCode(modelTypeCode);
        if (modelType == null) {
            throw new AiOutboundBlockedException();
        }
        String normalizedBaseUrl;
        try {
            normalizedBaseUrl = outboundPolicy.validateForSave(version.getBaseUrl());
        } catch (AiTargetRejectedException ex) {
            throw new AiOutboundBlockedException();
        }
        boolean keyless = !Boolean.TRUE.equals(version.getCredentialPresent());
        String apiKeyForSdk;
        if (keyless) {
            try {
                outboundPolicy.validateKeylessAllowed(normalizedBaseUrl);
            } catch (AiTargetRejectedException ex) {
                throw new AiOutboundBlockedException();
            }
            apiKeyForSdk = KEYLESS_PLACEHOLDER;
        } else {
            if (!credentialCipher.isConfigured()) {
                throw new AiCredentialUnavailableException();
            }
            apiKeyForSdk = credentialCipher.decrypt(
                    modelTypeCode,
                    version.getConfigId(),
                    version.getVersionNo(),
                    version.getCredentialCiphertext(),
                    version.getCredentialNonce(),
                    version.getCredentialKeyVersion()
            );
            if (apiKeyForSdk == null || apiKeyForSdk.isBlank()) {
                throw new AiCredentialUnavailableException();
            }
        }

        int timeoutMs = timeoutOverrideMs != null && timeoutOverrideMs > 0
                ? timeoutOverrideMs
                : version.getTimeoutMs() == null ? 60_000 : version.getTimeoutMs();
        int maxRetries = maxRetriesOverride != null && maxRetriesOverride >= 0
                ? maxRetriesOverride
                : version.getMaxRetries() == null ? 0 : version.getMaxRetries();
        Duration sdkTimeout = Duration.ofMillis(timeoutMs);
        Timeout timeout = Timeout.builder()
                .connect(sdkTimeout)
                .read(sdkTimeout)
                .write(sdkTimeout)
                .request(sdkTimeout)
                .build();

        RestrictedHttpClient transport = new RestrictedHttpClient(outboundPolicy, normalizedBaseUrl, keyless, timeoutMs);
        OpenAIClient openAiClient = null;
        try {
            ClientOptions options = ClientOptions.builder()
                    .httpClient(transport)
                    .baseUrl(normalizedBaseUrl)
                    .apiKey(apiKeyForSdk)
                    .timeout(timeout)
                    .maxRetries(maxRetries)
                    .disableTelemetry(true)
                    .logLevel(LogLevel.OFF)
                    .putHeader("User-Agent", "LearnLoop-ai")
                    .build();
            openAiClient = new OpenAIClientImpl(options);
            OpenAiChatModel chatModel = null;
            ChatClient chatClient = null;
            OpenAiEmbeddingModel embeddingModel = null;
            if (modelType == AiModelType.CHAT) {
                OpenAiChatOptions chatOptions = OpenAiChatOptions.builder()
                        .model(version.getModelName())
                        .temperature(version.getTemperature())
                        .maxTokens(version.getMaxOutputTokens())
                        .timeout(sdkTimeout)
                        .build();
                chatModel = OpenAiChatModel.builder()
                        .openAiClient(openAiClient)
                        .openAiClientAsync(openAiClient.async())
                        .options(chatOptions)
                        .observationRegistry(ObservationRegistry.NOOP)
                        .build();
                chatClient = ChatClient.builder(chatModel).build();
            } else {
                OpenAiEmbeddingOptions.Builder embeddingOptions = OpenAiEmbeddingOptions.builder()
                        .model(version.getModelName())
                        .timeout(sdkTimeout);
                if (Boolean.TRUE.equals(version.getOutputDimensionsEnabled())) {
                    embeddingOptions.dimensions(version.getDimensions());
                }
                embeddingModel = OpenAiEmbeddingModel.builder()
                        .openAiClient(openAiClient)
                        .options(embeddingOptions.build())
                        .metadataMode(MetadataMode.NONE)
                        .observationRegistry(ObservationRegistry.NOOP)
                        .build();
            }
            return new AiModelClientInstance(version, ephemeral, transport, openAiClient,
                    chatModel, chatClient, embeddingModel);
        } catch (RuntimeException ex) {
            try {
                transport.close();
            } catch (Exception ignored) {
                // ignore
            }
            if (openAiClient != null) {
                try {
                    openAiClient.close();
                } catch (Exception ignored) {
                    // ignore
                }
            }
            throw ex;
        }
    }
}
