package cn.learnloop.system.ai.qa.domain.enums;

/**
 * 历史问答证据保护状态：NONE 可展示；RESTRICTED 当前失权/删除可随恢复解除；
 * PURGED 依据已被永久清理，不可恢复。
 */
public enum QaProtectionState {
    NONE,
    RESTRICTED,
    PURGED;

    public static QaProtectionState combine(QaProtectionState left, QaProtectionState right) {
        if (left == PURGED || right == PURGED) {
            return PURGED;
        }
        if (left == RESTRICTED || right == RESTRICTED) {
            return RESTRICTED;
        }
        return NONE;
    }
}
