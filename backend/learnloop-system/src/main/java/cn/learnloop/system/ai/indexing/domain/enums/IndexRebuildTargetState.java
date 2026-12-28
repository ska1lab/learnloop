package cn.learnloop.system.ai.indexing.domain.enums;

/**
 * 向量空间切换后单个资料版本的重建目标状态。
 */
public enum IndexRebuildTargetState {
    PENDING,
    READY,
    FAILED,
    EXCLUDED;

    public boolean resolved() {
        return this == READY || this == EXCLUDED;
    }
}
