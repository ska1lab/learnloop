package cn.learnloop.module.infra.service.file;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.module.infra.dal.dataobject.InfraFileDO;
import cn.learnloop.module.infra.dal.mapper.InfraFileMapper;
import cn.learnloop.module.infra.enums.InfraErrorCodeConstants;
import org.springframework.util.StringUtils;

import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.util.HexFormat;
import java.util.Locale;
import java.util.UUID;

/**
 * 文件元数据与上传/下载服务：强制校验非空、扩展名白名单与大小上限。
 */
public class InfraFileServiceImpl implements InfraFileService {

    private final InfraFileMapper fileMapper;
    private final FileStorageClient storageClient;
    private final FileStorageProperties properties;

    public InfraFileServiceImpl(InfraFileMapper fileMapper,
                                FileStorageClient storageClient,
                                FileStorageProperties properties) {
        this.fileMapper = fileMapper;
        this.storageClient = storageClient;
        this.properties = properties;
    }

    @Override
    public InfraFileDO upload(Long uploaderId, Long courseId, String originalName, String contentType, byte[] content) {
        if (content == null || content.length == 0) {
            throw new ServiceException(InfraErrorCodeConstants.FILE_EMPTY);
        }
        if (content.length > properties.getMaxSizeBytes()) {
            throw new ServiceException(InfraErrorCodeConstants.FILE_SIZE_EXCEEDED);
        }
        String safeName = sanitizeFilename(originalName);
        String ext = extractExtension(safeName);
        if (!StringUtils.hasText(ext) || !properties.getAllowedExtensions().contains(ext)) {
            throw new ServiceException(InfraErrorCodeConstants.FILE_TYPE_NOT_ALLOWED);
        }

        LocalDate today = LocalDate.now();
        String relativePath = String.format("%d/%02d/%s.%s",
                today.getYear(), today.getMonthValue(), UUID.randomUUID(), ext);
        String storedPath = storageClient.store(relativePath, content);

        InfraFileDO meta = new InfraFileDO();
        meta.setCourseId(courseId);
        meta.setUploaderId(uploaderId);
        meta.setOriginalName(safeName);
        meta.setStoragePath(storedPath);
        meta.setStorageType(storageClient.storageType());
        meta.setContentType(StringUtils.hasText(contentType) ? contentType : "application/octet-stream");
        meta.setSizeBytes((long) content.length);
        meta.setSha256(sha256Hex(content));
        fileMapper.insert(meta);
        return meta;
    }

    @Override
    public InfraFileDO getFileMeta(Long id) {
        InfraFileDO meta = fileMapper.selectById(id);
        if (meta == null) {
            throw new ServiceException(InfraErrorCodeConstants.FILE_NOT_EXISTS);
        }
        return meta;
    }

    @Override
    public byte[] download(Long id) {
        InfraFileDO meta = getFileMeta(id);
        return storageClient.load(meta.getStoragePath());
    }

    @Override
    public void delete(Long id) {
        InfraFileDO meta = getFileMeta(id);
        storageClient.delete(meta.getStoragePath());
        fileMapper.deleteById(id);
    }

    private static String sanitizeFilename(String originalName) {
        if (!StringUtils.hasText(originalName)) {
            return "unnamed";
        }
        String normalized = originalName.replace('\\', '/');
        int idx = normalized.lastIndexOf('/');
        return idx >= 0 ? normalized.substring(idx + 1) : normalized;
    }

    private static String extractExtension(String filename) {
        int dot = filename.lastIndexOf('.');
        if (dot < 0 || dot == filename.length() - 1) {
            return "";
        }
        return filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    private static String sha256Hex(byte[] bytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
        }
    }
}
