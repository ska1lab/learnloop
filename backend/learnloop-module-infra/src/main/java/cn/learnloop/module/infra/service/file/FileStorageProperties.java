package cn.learnloop.module.infra.service.file;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.Set;

/**
 * 文件存储配置（前缀：learnloop.infra.storage）。
 */
@Data
@ConfigurationProperties(prefix = "learnloop.infra.storage")
public class FileStorageProperties {

    /** 本地存储根目录 */
    private String basePath = "./data/uploads";

    /** 单文件最大字节数（默认 20MB） */
    private long maxSizeBytes = 20L * 1024 * 1024;

    /** 允许上传的文件扩展名（小写，不含点） */
    private Set<String> allowedExtensions = Set.of(
            "pdf", "doc", "docx", "ppt", "pptx", "txt", "md", "csv", "png", "jpg", "jpeg"
    );
}
