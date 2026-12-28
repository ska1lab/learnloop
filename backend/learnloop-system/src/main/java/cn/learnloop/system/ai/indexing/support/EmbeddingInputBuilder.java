package cn.learnloop.system.ai.indexing.support;

/**
 * 嵌入输入构建（v1）：稳定上下文前缀 + 换行 + 原文切片；无前缀时仅使用原文切片。
 * <p>不重写切片内容，保证模型输入与原文证据可追溯。</p>
 */
public final class EmbeddingInputBuilder {

    public static final String EMBEDDING_INPUT_VERSION = "v1";

    /**
     * 与 {@code ChunkingProfileResolver} 预留的 100 字符预算匹配：前缀最多 99 字符，另 1 字符为换行分隔符。
     */
    public static final int MAX_CONTEXT_PREFIX_CHARS = 99;

    private static final int CONTEXT_SEPARATOR_CHARS = 1;

    private EmbeddingInputBuilder() {
    }

    public static String build(String contextPrefix, String content) {
        return join(contextPrefix == null ? "" : contextPrefix.strip(), content);
    }

    /**
     * 按模型最大输入长度构建嵌入输入：前缀受固定预留预算与实际剩余长度双重约束，
     * 超长前缀按 UTF-16 长度安全截断（不拆分代理对），原文切片保持原样以保留证据可追溯性。
     */
    public static String buildForModel(String contextPrefix, String content, Integer maxInputLength) {
        if (content == null) {
            throw new IllegalArgumentException("切片原文不能为空");
        }
        String prefix = contextPrefix == null ? "" : contextPrefix.strip();
        int maxPrefixChars = MAX_CONTEXT_PREFIX_CHARS;
        if (maxInputLength != null) {
            int remaining = maxInputLength - content.length() - CONTEXT_SEPARATOR_CHARS;
            maxPrefixChars = Math.min(maxPrefixChars, Math.max(0, remaining));
        }
        String clipped = prefix.length() <= maxPrefixChars
                ? prefix
                : clipCodeUnits(prefix, maxPrefixChars).stripTrailing();
        return clipped.isEmpty() ? content : clipped + "\n" + content;
    }

    private static String join(String prefix, String content) {
        if (content == null) {
            throw new IllegalArgumentException("切片原文不能为空");
        }
        return prefix.isEmpty() ? content : prefix + "\n" + content;
    }

    private static String clipCodeUnits(String value, int maxCodeUnits) {
        int end = Math.min(maxCodeUnits, value.length());
        if (end > 0 && end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))) {
            end -= 1;
        }
        return value.substring(0, end);
    }

    public static boolean fits(String input, Integer maxInputLength) {
        return input != null && maxInputLength != null && maxInputLength > 0
                && input.length() <= maxInputLength;
    }

    public static void requireFits(String input, Integer maxInputLength) {
        if (input == null) {
            throw new IllegalArgumentException("嵌入输入不能为空");
        }
        if (!fits(input, maxInputLength)) {
            throw new IllegalArgumentException("嵌入输入长度超出模型上限");
        }
    }
}
