package cn.learnloop.module.infra.service.file;

/**
 * 文件存储客户端抽象（后续可扩展 MinIO / S3 / OSS 实现）。
 */
public interface FileStorageClient {

    String storageType();

    String store(String relativePath, byte[] content);

    byte[] load(String storagePath);

    void delete(String storagePath);
}
