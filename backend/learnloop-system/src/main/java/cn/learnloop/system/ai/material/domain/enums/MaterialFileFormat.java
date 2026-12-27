package cn.learnloop.system.ai.material.domain.enums;

import java.util.Locale;

/**
 * 支持的资料原件格式、扩展名、内容类型与单文件上限（ADR 0012）。
 */
public enum MaterialFileFormat {
    PDF("pdf", "application/pdf", 50L * 1024 * 1024),
    PPTX("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation", 50L * 1024 * 1024),
    DOCX("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document", 30L * 1024 * 1024),
    TXT("txt", "text/plain; charset=utf-8", 5L * 1024 * 1024),
    MD("md", "text/markdown; charset=utf-8", 5L * 1024 * 1024);

    private final String extension;
    private final String contentType;
    private final long maxBytes;

    MaterialFileFormat(String extension, String contentType, long maxBytes) {
        this.extension = extension;
        this.contentType = contentType;
        this.maxBytes = maxBytes;
    }

    public String extension() {
        return extension;
    }

    public String contentType() {
        return contentType;
    }

    public long maxBytes() {
        return maxBytes;
    }

    /**
     * 仅按服务端清洗后的文件名扩展名识别格式，不做内容嗅探扩展。
     */
    public static MaterialFileFormat fromFileName(String fileName) {
        if (fileName == null) {
            return null;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        int dot = lower.lastIndexOf('.');
        if (dot < 0 || dot == lower.length() - 1) {
            return null;
        }
        String ext = lower.substring(dot + 1);
        return switch (ext) {
            case "pdf" -> PDF;
            case "pptx" -> PPTX;
            case "docx" -> DOCX;
            case "txt" -> TXT;
            case "md", "markdown" -> MD;
            default -> null;
        };
    }
}
