package cn.learnloop.system.ai.material.domain.enums;

/**
 * 资料版本状态：CURRENT 当前版本、CANDIDATE 待发布候选、HISTORY 历史、INVALIDATED 失效候选、PURGED 已清理。
 */
public enum MaterialVersionState {
    CURRENT,
    CANDIDATE,
    HISTORY,
    INVALIDATED,
    PURGED
}
