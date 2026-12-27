package cn.learnloop.system.ai.service.model;

/**
 * 调用方模型调用结果承载：业务值 + token 用量（缺失为 null）。
 */
public record AiCallOutput<T>(T value, Integer inputTokens, Integer outputTokens, Integer totalTokens) {

    public static <T> AiCallOutput<T> of(T value) {
        return new AiCallOutput<>(value, null, null, null);
    }

    public static <T> AiCallOutput<T> withUsage(T value, Integer inputTokens, Integer outputTokens, Integer totalTokens) {
        return new AiCallOutput<>(value, inputTokens, outputTokens, totalTokens);
    }
}
