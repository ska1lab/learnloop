package cn.learnloop.system.ai.material.storage;

import java.nio.file.Path;

/**
 * 已原子移入私有对象目录的原件（存储键为服务端生成的随机 UUID）。
 */
public record StoredMaterialFile(
        String storageKey,
        Path path
) {
}
