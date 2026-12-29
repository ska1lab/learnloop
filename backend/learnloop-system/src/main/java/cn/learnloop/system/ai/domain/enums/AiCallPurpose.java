package cn.learnloop.system.ai.domain.enums;

/**
 * 每次实际外部模型调用的用途分类。
 */
public enum AiCallPurpose {
    EMBEDDING,
    ANSWER_GENERATION,
    CITATION_REPAIR,
    RETRIEVAL_DIAGNOSTIC,
    ADMIN_CONNECTIVITY_TEST,
    AGENT_GENERATION,
    AGENT_TOOL_RETRIEVAL
}
