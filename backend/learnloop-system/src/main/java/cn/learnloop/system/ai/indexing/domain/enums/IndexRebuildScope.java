package cn.learnloop.system.ai.indexing.domain.enums;

/**
 * 教师触发重建的范围。
 */
public enum IndexRebuildScope {
    COURSE,
    MATERIAL;

    public static IndexRebuildScope fromCode(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        for (IndexRebuildScope value : values()) {
            if (value.name().equals(raw.strip())) {
                return value;
            }
        }
        return null;
    }
}
