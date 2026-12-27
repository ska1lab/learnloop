package cn.learnloop.system.ai.material.service;

import cn.learnloop.system.ai.material.domain.enums.MaterialOperation;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Collection;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.TreeSet;

/**
 * 课程资料领域纯规则工具（幂等请求摘要、单段 HTTP Range 解析、安全 Content-Disposition），无 IO 副作用。
 */
public final class MaterialRules {

    public static final int HTTP_OK = 200;
    public static final int HTTP_PARTIAL_CONTENT = 206;
    public static final int HTTP_RANGE_NOT_SATISFIABLE = 416;
    public static final int MAX_FAILURE_REASON_LENGTH = 500;

    private static final String RFC5987_ATTR_CHARS = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-._~";

    private MaterialRules() {
    }

    public record RangeResult(int status, long start, long end) {

        public boolean satisfiable() {
            return status != HTTP_RANGE_NOT_SATISFIABLE;
        }

        public boolean partial() {
            return status == HTTP_PARTIAL_CONTENT;
        }

        public static RangeResult unsatisfiable() {
            return new RangeResult(HTTP_RANGE_NOT_SATISFIABLE, 0, 0);
        }
    }

    /**
     * 上传请求摘要：包含文件 SHA-256、规范化文件名与元数据、排序后的知识点 ID。
     */
    public static String computeUploadRequestHash(String fileSha256,
                                                  String originalFileName,
                                                  String name,
                                                  String description,
                                                  String category,
                                                  Collection<Long> knowledgePointIds) {
        String canonical = String.join("\u001F",
                MaterialOperation.UPLOAD.name(),
                nullSafe(fileSha256),
                nullSafe(trimToNull(originalFileName)),
                nullSafe(trimToNull(name)),
                nullSafe(trimToNull(description)),
                nullSafe(trimToNull(category)),
                canonicalIds(knowledgePointIds)
        );
        return sha256Hex(canonical);
    }

    /**
     * 替换请求摘要：包含文件 SHA-256、规范化文件名、目标资料 ID 与 expectedVersion。
     */
    public static String computeReplaceRequestHash(String fileSha256,
                                                   String originalFileName,
                                                   Long materialId,
                                                   Integer expectedVersion) {
        String canonical = String.join("\u001F",
                MaterialOperation.REPLACE.name(),
                nullSafe(fileSha256),
                nullSafe(trimToNull(originalFileName)),
                materialId == null ? "" : String.valueOf(materialId),
                expectedVersion == null ? "" : String.valueOf(expectedVersion)
        );
        return sha256Hex(canonical);
    }

    public static String sha256Hex(String canonical) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    /**
     * 解析单段 HTTP Range。仅支持 {@code bytes=start-end}、{@code bytes=start-}、{@code bytes=-suffix}；
     * 多段、越界、非数字或超长一律返回 416。
     */
    public static RangeResult parseRange(String rangeHeader, long totalSize) {
        if (totalSize <= 0) {
            return RangeResult.unsatisfiable();
        }
        if (rangeHeader == null || rangeHeader.isBlank()) {
            return new RangeResult(HTTP_OK, 0, totalSize - 1);
        }
        String header = rangeHeader.strip();
        if (header.length() < 6 || !header.regionMatches(true, 0, "bytes=", 0, 6)) {
            return RangeResult.unsatisfiable();
        }
        String spec = header.substring(6).strip();
        if (spec.isEmpty() || spec.indexOf(',') >= 0) {
            return RangeResult.unsatisfiable();
        }
        int dash = spec.indexOf('-');
        if (dash < 0 || spec.indexOf('-', dash + 1) >= 0) {
            return RangeResult.unsatisfiable();
        }
        String startPart = spec.substring(0, dash).strip();
        String endPart = spec.substring(dash + 1).strip();
        if (startPart.isEmpty() && endPart.isEmpty()) {
            return RangeResult.unsatisfiable();
        }
        try {
            if (startPart.isEmpty()) {
                long suffix = parseNonNegativeDecimal(endPart);
                if (suffix <= 0) {
                    return RangeResult.unsatisfiable();
                }
                long start = Math.max(0, totalSize - suffix);
                return new RangeResult(HTTP_PARTIAL_CONTENT, start, totalSize - 1);
            }
            long start = parseNonNegativeDecimal(startPart);
            if (start >= totalSize) {
                return RangeResult.unsatisfiable();
            }
            long end;
            if (endPart.isEmpty()) {
                end = totalSize - 1;
            } else {
                end = parseNonNegativeDecimal(endPart);
                if (end < start) {
                    return RangeResult.unsatisfiable();
                }
                end = Math.min(end, totalSize - 1);
            }
            return new RangeResult(HTTP_PARTIAL_CONTENT, start, end);
        } catch (NumberFormatException ex) {
            return RangeResult.unsatisfiable();
        }
    }

    private static long parseNonNegativeDecimal(String raw) {
        if (raw.isEmpty() || raw.length() > 19) {
            throw new NumberFormatException("invalid range number");
        }
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c < '0' || c > '9') {
                throw new NumberFormatException("invalid range number");
            }
        }
        return Long.parseLong(raw);
    }

    /**
     * 生成安全附件头：ASCII 回退名 + RFC 5987 UTF-8 编码名，剥离控制字符与路径/引号注入。
     */
    public static String contentDisposition(String originalFileName) {
        String name = originalFileName == null ? "" : originalFileName.strip();
        StringBuilder ascii = new StringBuilder();
        for (int i = 0; i < name.length() && ascii.length() < 180; i++) {
            char c = name.charAt(i);
            if (c >= 0x20 && c <= 0x7E && c != '"' && c != '\\' && c != '%') {
                ascii.append(c);
            } else {
                ascii.append('_');
            }
        }
        String fallback = ascii.toString().strip();
        if (fallback.isEmpty() || fallback.equals(".") || fallback.equals("..")) {
            fallback = "material";
        }
        StringBuilder encoded = new StringBuilder();
        for (byte b : name.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xFF;
            if (c < 0x80 && RFC5987_ATTR_CHARS.indexOf(c) >= 0) {
                encoded.append((char) c);
            } else {
                encoded.append('%').append(Character.toUpperCase(Character.forDigit((c >> 4) & 0xF, 16)))
                        .append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
            }
        }
        return "attachment; filename=\"" + fallback + "\"; filename*=UTF-8''" + encoded;
    }

    public static String sanitizeFailureReason(String raw) {
        if (raw == null) {
            return null;
        }
        String cleaned = raw.replaceAll("[\\p{Cntrl}]", " ").strip();
        if (cleaned.isEmpty()) {
            return null;
        }
        return cleaned.length() <= MAX_FAILURE_REASON_LENGTH ? cleaned : cleaned.substring(0, MAX_FAILURE_REASON_LENGTH);
    }

    public static String trimToNull(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String canonicalIds(Collection<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return "";
        }
        TreeSet<Long> sorted = new TreeSet<>();
        for (Long id : ids) {
            if (id != null) {
                sorted.add(id);
            }
        }
        StringBuilder sb = new StringBuilder();
        for (Long id : sorted) {
            if (!sb.isEmpty()) {
                sb.append(',');
            }
            sb.append(id);
        }
        return sb.toString();
    }

    private static String nullSafe(String s) {
        return s == null ? "" : s;
    }
}
