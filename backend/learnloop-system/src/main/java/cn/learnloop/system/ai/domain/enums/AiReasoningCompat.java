package cn.learnloop.system.ai.domain.enums;

/**
 * 对话模型对思考内容字段的兼容选项。
 * <p>NONE 表示仅期望标准 content；REASONING_CONTENT 预留给兼容返回 reasoning_content 字段的服务商。</p>
 */
public enum AiReasoningCompat {
    NONE,
    REASONING_CONTENT
}
