package cn.learnloop.system.ai.material.storage;

import java.time.Instant;

/**
 * 私有对象目录中的原件枚举项（仅供孤立文件清理使用）。
 */
public record StoredObjectInfo(
        String storageKey,
        Instant lastModified
) {
}
