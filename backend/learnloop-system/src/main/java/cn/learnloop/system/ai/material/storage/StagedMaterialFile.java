package cn.learnloop.system.ai.material.storage;

import cn.learnloop.system.ai.material.domain.enums.MaterialFileFormat;

import java.nio.file.Path;

/**
 * 已完成暂存、大小与 SHA-256 计算的待登记原件。
 */
public record StagedMaterialFile(
        Path path,
        String sha256,
        long sizeBytes,
        MaterialFileFormat format
) {
}
