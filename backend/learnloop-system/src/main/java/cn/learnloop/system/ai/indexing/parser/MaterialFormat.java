package cn.learnloop.system.ai.indexing.parser;

import java.util.Locale;
import java.util.Optional;

/**
 * 课程资料解析支持的五类格式（M3-E04）。
 */
public enum MaterialFormat {

    PDF("pdf"),
    PPTX("pptx"),
    DOCX("docx"),
    TXT("txt"),
    MARKDOWN("md");

    private final String code;

    MaterialFormat(String code) {
        this.code = code;
    }

    public String code() {
        return code;
    }

    /**
     * 按文件扩展名识别格式；仅识别受支持的五类扩展名，不访问文件系统或网络。
     */
    public static Optional<MaterialFormat> fromFileName(String fileName) {
        if (fileName == null) {
            return Optional.empty();
        }
        String normalized = fileName.strip().toLowerCase(Locale.ROOT);
        if (normalized.endsWith(".pdf")) {
            return Optional.of(PDF);
        }
        if (normalized.endsWith(".pptx")) {
            return Optional.of(PPTX);
        }
        if (normalized.endsWith(".docx")) {
            return Optional.of(DOCX);
        }
        if (normalized.endsWith(".txt")) {
            return Optional.of(TXT);
        }
        if (normalized.endsWith(".md") || normalized.endsWith(".markdown")) {
            return Optional.of(MARKDOWN);
        }
        return Optional.empty();
    }
}
