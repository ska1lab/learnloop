package cn.learnloop.module.infra.service.audit;

import java.util.regex.Pattern;

/**
 * 审计日志敏感信息脱敏工具：屏蔽 password / apiKey / token / secret / authorization。
 */
public final class AuditSensitiveDataMasker {

    private static final Pattern JSON_SECRET_PATTERN = Pattern.compile(
            "(?i)(\"(?:password|passwd|apiKey|api_key|apiKeyEncrypted|accessToken|refreshToken|secret|token|authorization)\"\\s*:\\s*\")([^\"]*)(\")"
    );

    private static final Pattern KV_SECRET_PATTERN = Pattern.compile(
            "(?i)((?:password|passwd|apiKey|api_key|accessToken|refreshToken|secret|token|authorization)\\s*=\\s*)([^\\s,&;]+)"
    );

    private AuditSensitiveDataMasker() {
    }

    public static String mask(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String masked = JSON_SECRET_PATTERN.matcher(raw).replaceAll("$1******$3");
        return KV_SECRET_PATTERN.matcher(masked).replaceAll("$1******");
    }
}
