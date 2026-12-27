package cn.learnloop.system.ai.domain.bo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonSetter;
import lombok.AccessLevel;
import lombok.Getter;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * 模型版本调用参数公共入参（严格白名单，显式记录字段是否出现以区分“未传”与“置空/跨类型字段”）。
 */
@Getter
public abstract class AiModelVersionFieldsBO {

    private String provider;
    private String baseUrl;
    private String modelName;
    private String credentialAction;
    private String apiKey;

    private Integer timeoutMs;
    private Integer maxRetries;

    // Chat 专用
    private Double temperature;
    private Integer maxOutputTokens;
    private Integer contextWindow;
    private Boolean streamEnabled;
    private String reasoningCompat;

    // Embedding 专用
    private Integer dimensions;
    private Integer maxInputLength;
    private Integer maxBatchSize;
    private Boolean outputDimensionsEnabled;
    private String inputProcessingVersion;

    @Getter(AccessLevel.NONE)
    private boolean apiKeyPresent;
    @Getter(AccessLevel.NONE)
    private boolean temperaturePresent;
    @Getter(AccessLevel.NONE)
    private boolean maxOutputTokensPresent;
    @Getter(AccessLevel.NONE)
    private boolean contextWindowPresent;
    @Getter(AccessLevel.NONE)
    private boolean streamEnabledPresent;
    @Getter(AccessLevel.NONE)
    private boolean reasoningCompatPresent;
    @Getter(AccessLevel.NONE)
    private boolean dimensionsPresent;
    @Getter(AccessLevel.NONE)
    private boolean maxInputLengthPresent;
    @Getter(AccessLevel.NONE)
    private boolean maxBatchSizePresent;
    @Getter(AccessLevel.NONE)
    private boolean outputDimensionsEnabledPresent;
    @Getter(AccessLevel.NONE)
    private boolean inputProcessingVersionPresent;

    @Getter(AccessLevel.NONE)
    private final Set<String> unknownFields = new LinkedHashSet<>();

    @JsonSetter("provider")
    public void setProvider(String provider) {
        this.provider = provider;
    }

    @JsonSetter("baseUrl")
    public void setBaseUrl(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    @JsonSetter("modelName")
    public void setModelName(String modelName) {
        this.modelName = modelName;
    }

    @JsonSetter("credentialAction")
    public void setCredentialAction(String credentialAction) {
        this.credentialAction = credentialAction;
    }

    @JsonSetter("apiKey")
    public void setApiKey(String apiKey) {
        this.apiKey = apiKey;
        this.apiKeyPresent = true;
    }

    @JsonSetter("timeoutMs")
    public void setTimeoutMs(Integer timeoutMs) {
        this.timeoutMs = timeoutMs;
    }

    @JsonSetter("maxRetries")
    public void setMaxRetries(Integer maxRetries) {
        this.maxRetries = maxRetries;
    }

    @JsonSetter("temperature")
    public void setTemperature(Double temperature) {
        this.temperature = temperature;
        this.temperaturePresent = true;
    }

    @JsonSetter("maxOutputTokens")
    public void setMaxOutputTokens(Integer maxOutputTokens) {
        this.maxOutputTokens = maxOutputTokens;
        this.maxOutputTokensPresent = true;
    }

    @JsonSetter("contextWindow")
    public void setContextWindow(Integer contextWindow) {
        this.contextWindow = contextWindow;
        this.contextWindowPresent = true;
    }

    @JsonSetter("streamEnabled")
    public void setStreamEnabled(Boolean streamEnabled) {
        this.streamEnabled = streamEnabled;
        this.streamEnabledPresent = true;
    }

    @JsonSetter("reasoningCompat")
    public void setReasoningCompat(String reasoningCompat) {
        this.reasoningCompat = reasoningCompat;
        this.reasoningCompatPresent = true;
    }

    @JsonSetter("dimensions")
    public void setDimensions(Integer dimensions) {
        this.dimensions = dimensions;
        this.dimensionsPresent = true;
    }

    @JsonSetter("maxInputLength")
    public void setMaxInputLength(Integer maxInputLength) {
        this.maxInputLength = maxInputLength;
        this.maxInputLengthPresent = true;
    }

    @JsonSetter("maxBatchSize")
    public void setMaxBatchSize(Integer maxBatchSize) {
        this.maxBatchSize = maxBatchSize;
        this.maxBatchSizePresent = true;
    }

    @JsonSetter("outputDimensionsEnabled")
    public void setOutputDimensionsEnabled(Boolean outputDimensionsEnabled) {
        this.outputDimensionsEnabled = outputDimensionsEnabled;
        this.outputDimensionsEnabledPresent = true;
    }

    @JsonSetter("inputProcessingVersion")
    public void setInputProcessingVersion(String inputProcessingVersion) {
        this.inputProcessingVersion = inputProcessingVersion;
        this.inputProcessingVersionPresent = true;
    }

    @JsonAnySetter
    public void captureUnknownField(String name, Object value) {
        if (name != null) {
            this.unknownFields.add(name);
        }
    }

    @JsonIgnore
    public boolean hasUnknownFields() {
        return !unknownFields.isEmpty();
    }

    public boolean apiKeyPresent() {
        return apiKeyPresent;
    }

    public boolean temperaturePresent() {
        return temperaturePresent;
    }

    public boolean maxOutputTokensPresent() {
        return maxOutputTokensPresent;
    }

    public boolean contextWindowPresent() {
        return contextWindowPresent;
    }

    public boolean streamEnabledPresent() {
        return streamEnabledPresent;
    }

    public boolean reasoningCompatPresent() {
        return reasoningCompatPresent;
    }

    public boolean dimensionsPresent() {
        return dimensionsPresent;
    }

    public boolean maxInputLengthPresent() {
        return maxInputLengthPresent;
    }

    public boolean maxBatchSizePresent() {
        return maxBatchSizePresent;
    }

    public boolean outputDimensionsEnabledPresent() {
        return outputDimensionsEnabledPresent;
    }

    public boolean inputProcessingVersionPresent() {
        return inputProcessingVersionPresent;
    }
}
