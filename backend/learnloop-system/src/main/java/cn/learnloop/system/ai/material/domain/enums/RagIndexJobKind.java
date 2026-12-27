package cn.learnloop.system.ai.material.domain.enums;

/**
 * 索引任务种类（E03 只登记/取消，E06 执行）。
 */
public enum RagIndexJobKind {
    INITIAL_INDEX,
    REPLACE_INDEX,
    RESTORE_RECHECK,
    REBUILD
}
