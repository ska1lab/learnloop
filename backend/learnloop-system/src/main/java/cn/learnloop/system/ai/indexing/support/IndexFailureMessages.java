package cn.learnloop.system.ai.indexing.support;

import java.util.Map;

/**
 * 索引失败/阻塞原因的脱敏映射：对外只输出固定中文说明与稳定代码，不透传供应商响应、异常 message、路径或正文。
 */
public final class IndexFailureMessages {

    private static final Map<String, String> MESSAGES = Map.ofEntries(
            Map.entry("MODEL_UNAVAILABLE", "向量模型未配置或已停用，待恢复后继续"),
            Map.entry("CREDENTIAL_UNAVAILABLE", "向量模型凭据暂不可用，等待管理员处理"),
            Map.entry("DIMENSION_MISMATCH", "向量维度与模型配置不一致，请检查向量模型配置"),
            Map.entry("AUTHENTICATION", "向量模型鉴权失败，请检查模型凭据配置"),
            Map.entry("INVALID_REQUEST", "向量模型拒绝了请求，请检查模型配置"),
            Map.entry("OUTBOUND_BLOCKED", "向量模型服务地址不在批准范围内"),
            Map.entry("REDIRECT_BLOCKED", "向量模型服务返回了被禁止的重定向"),
            Map.entry("RETRY_EXHAUSTED", "向量模型调用多次失败，已达到重试上限"),
            Map.entry("MALFORMED_RESPONSE", "向量模型返回内容异常，已停止处理"),
            Map.entry("CONNECTION", "向量模型连接失败，将按策略重试"),
            Map.entry("TIMEOUT", "向量模型调用超时，将按策略重试"),
            Map.entry("RATE_LIMITED", "向量模型限流，将按策略重试"),
            Map.entry("SERVER_ERROR", "向量模型服务暂时不可用，将按策略重试"),
            Map.entry("UNKNOWN", "向量模型调用失败，将按策略重试"),
            Map.entry("CONFIG_UNSUPPORTED", "当前向量模型配置不支持索引"),
            Map.entry("CONFIG_ANOMALY", "当前向量模型配置不支持索引或存在配置异常"),
            Map.entry("EMPTY_INPUT", "文件内容为空，无法索引"),
            Map.entry("UNSUPPORTED_FORMAT", "不支持的文件格式，无法索引"),
            Map.entry("FORMAT_MISMATCH", "文件内容与扩展名不匹配，无法索引"),
            Map.entry("FILE_TOO_LARGE", "文件大小超出解析上限"),
            Map.entry("ENCRYPTED", "文档已加密，无法解析"),
            Map.entry("CORRUPTED", "文档损坏或无法解析"),
            Map.entry("MALICIOUS_PACKAGE", "文档包含不安全的包结构，已拒绝解析"),
            Map.entry("LIMIT_EXCEEDED", "文档超出解析限额，无法索引"),
            Map.entry("DECODE_FAILED", "文档文本解码失败，无法索引"),
            Map.entry("NO_EXTRACTABLE_TEXT", "文档没有可提取的文字，无法索引"),
            Map.entry("PARSE_TIMEOUT", "文档解析超出时间预算"),
            Map.entry("MATERIAL_ORIGINAL_MISSING", "资料原件缺失或已请求清理"),
            Map.entry("MATERIAL_NOT_AVAILABLE", "资料已删除或不可用"),
            Map.entry("MATERIAL_PURGED", "资料已永久清理"),
            Map.entry("COURSE_ARCHIVED", "课程已归档，候选版本不再发布"),
            Map.entry("VERSION_NOT_PUBLISHABLE", "资料版本状态已变化，无法发布"),
            Map.entry("HIDDEN_CONTENT_UNCONFIRMED", "全课可见资料包含隐藏内容，待教师确认后继续"),
            Map.entry("HIDDEN_CONTENT_INDETERMINATE", "隐藏内容检测结果不可靠，不能向全课开放"),
            Map.entry("TEACHER_CANCELLED", "教师已取消索引任务"),
            Map.entry("MATERIAL_DELETED", "资料已删除，索引任务已取消"),
            Map.entry("VECTOR_SPACE_SWITCHED", "向量空间已切换，旧任务已取消"),
            Map.entry("VERSION_SUPERSEDED", "资料版本已被新版本替换"),
            Map.entry("RESTORE_RECHECK", "资料恢复后重新校验索引"),
            Map.entry("INCOMPLETE_EMBEDDING", "向量写入不完整，发布已中止"),
            Map.entry("EMBEDDING_INPUT_TOO_LONG", "切片嵌入输入超出模型输入上限"),
            Map.entry("INDEX_BUDGET_EXCEEDED", "索引执行超出时间预算，已停止"),
            Map.entry("LEASE_EXPIRED", "执行租约已过期，任务已回收待重试")
    );

    private static final String FALLBACK = "索引任务失败，请查看任务状态或联系管理员";

    private IndexFailureMessages() {
    }

    public static String normalizeCode(String rawCode) {
        if (rawCode == null || rawCode.isBlank()) {
            return "UNKNOWN";
        }
        String trimmed = rawCode.strip();
        if (trimmed.length() > 64) {
            return trimmed.substring(0, 64);
        }
        return trimmed;
    }

    public static String messageFor(String failureCode) {
        if (failureCode == null || failureCode.isBlank()) {
            return null;
        }
        String message = MESSAGES.get(failureCode.strip());
        return message == null ? FALLBACK : message;
    }

    /**
     * 对外展示的脱敏原因永远按稳定代码映射生成，绝不透传数据库原始文本。
     */
    public static String sanitizeReason(String failureCode, String ignoredRawReason) {
        String message = messageFor(failureCode);
        return message == null ? null : truncate(message);
    }

    public static String reasonFor(String failureCode) {
        return messageFor(normalizeCode(failureCode));
    }

    private static String truncate(String value) {
        return value.length() <= 500 ? value : value.substring(0, 500);
    }
}
