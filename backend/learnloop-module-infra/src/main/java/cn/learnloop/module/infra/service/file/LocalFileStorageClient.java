package cn.learnloop.module.infra.service.file;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.module.infra.enums.InfraErrorCodeConstants;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * 本地文件系统存储实现（内置路径穿越防护）。
 */
public class LocalFileStorageClient implements FileStorageClient {

    private final Path baseDir;

    public LocalFileStorageClient(FileStorageProperties properties) {
        this.baseDir = Path.of(properties.getBasePath()).toAbsolutePath().normalize();
    }

    @Override
    public String storageType() {
        return "local";
    }

    @Override
    public String store(String relativePath, byte[] content) {
        Path target = resolveSafePath(relativePath);
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, content);
            return baseDir.relativize(target).toString().replace('\\', '/');
        } catch (IOException ex) {
            throw new ServiceException(InfraErrorCodeConstants.FILE_STORAGE_ERROR, "写入文件失败");
        }
    }

    @Override
    public byte[] load(String storagePath) {
        Path target = resolveSafePath(storagePath);
        if (!Files.exists(target)) {
            throw new ServiceException(InfraErrorCodeConstants.FILE_NOT_EXISTS);
        }
        try {
            return Files.readAllBytes(target);
        } catch (IOException ex) {
            throw new ServiceException(InfraErrorCodeConstants.FILE_STORAGE_ERROR, "读取文件失败");
        }
    }

    @Override
    public void delete(String storagePath) {
        Path target = resolveSafePath(storagePath);
        try {
            Files.deleteIfExists(target);
        } catch (IOException ex) {
            throw new ServiceException(InfraErrorCodeConstants.FILE_STORAGE_ERROR, "删除文件失败");
        }
    }

    private Path resolveSafePath(String relativePath) {
        Path resolved = baseDir.resolve(relativePath).normalize();
        if (!resolved.startsWith(baseDir)) {
            throw new ServiceException(InfraErrorCodeConstants.FILE_STORAGE_ERROR, "非法文件路径");
        }
        return resolved;
    }
}
