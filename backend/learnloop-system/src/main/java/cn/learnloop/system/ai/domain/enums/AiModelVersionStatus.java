package cn.learnloop.system.ai.domain.enums;

/**
 * 模型配置版本状态机：DRAFT → ACTIVE → SUPERSEDED；草稿可被 DISCARDED。
 */
public enum AiModelVersionStatus {
    DRAFT,
    ACTIVE,
    SUPERSEDED,
    DISCARDED
}
