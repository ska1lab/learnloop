package cn.learnloop.system.ai.material.domain.enums;

/**
 * 资料版本索引状态（由 E06 消费/更新，E03 仅登记为 PENDING 并在恢复时复位）。
 */
public enum MaterialIndexStatus {
    PENDING,
    INDEXING,
    READY,
    FAILED
}
