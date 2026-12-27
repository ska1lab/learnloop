package cn.learnloop.system.ai.material.service;

import cn.learnloop.system.ai.material.domain.enums.MaterialFileFormat;

import java.nio.file.Path;

/**
 * 原件下载结果元数据：状态码 200/206/416、总大小、字节范围、安全文件名、格式与私有对象物理路径。
 * <p>物理路径仅在服务端 Controller 流式输出时使用，任何响应 JSON 或错误信息都不得包含它。</p>
 */
public record MaterialDownload(
        int status,
        long totalSize,
        long start,
        long end,
        String originalFileName,
        MaterialFileFormat format,
        Path objectPath
) {

    public boolean rangeNotSatisfiable() {
        return status == MaterialRules.HTTP_RANGE_NOT_SATISFIABLE;
    }

    public long contentLength() {
        if (rangeNotSatisfiable() || objectPath == null) {
            return 0L;
        }
        return end - start + 1;
    }
}
