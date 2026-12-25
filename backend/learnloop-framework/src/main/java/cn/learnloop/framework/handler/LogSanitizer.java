package cn.learnloop.framework.handler;

import java.util.regex.Pattern;

/**
 * 运行日志脱敏工具：掩码凭据、令牌、Cookie、受限改密凭据、BCrypt 哈希与 64 位摘要，并限制消息长度。
 */
public final class LogSanitizer {

    private static final int MAX_MESSAGE_LENGTH = 300;
    private static final String SENSITIVE_KEYS =
            "password|oldPassword|newPassword|temporaryPassword|passwordHash|password_hash|"
                    + "accessToken|access_token|refreshToken|refresh_token|"
                    + "changePasswordToken|change_password_token|tokenHash|token_hash|"
                    + "db_password|learnloop_demo_password|spring_data_redis_password|learnloop_bootstrap_admin_password|"
                    + "secret|token|cookie|authorization";

    private static final Pattern CONTROL_CHARS = Pattern.compile("[\\r\\n\\t]+");
    private static final Pattern BEARER_PATTERN = Pattern.compile("(?i)(bearer\\s+)[^\\s\"',;)\\]}]+");
    private static final Pattern COOKIE_TOKEN_PATTERN = Pattern.compile(
            "(?i)((?:ll_web_refresh|ll_mobile_refresh)\\s*=\\s*)[^\\s\"',;)\\]}]+");
    private static final Pattern PW_CHANGE_HEADER_PATTERN = Pattern.compile(
            "(?i)(x-password-change-token\\s*[:=]\\s*)[^\\s\"',;)\\]}]+");
    private static final Pattern JSON_KV_PATTERN = Pattern.compile(
            "(?i)(\"(?:" + SENSITIVE_KEYS + ")\"\\s*:\\s*\")([^\"]*)(\")");
    private static final Pattern QUOTED_KV_PATTERN = Pattern.compile(
            "(?i)\\b(" + SENSITIVE_KEYS + ")\\s*([=:])\\s*([\"'])(?:\\\\.|(?!\\3).)*\\3");
    private static final Pattern PLAIN_KV_PATTERN = Pattern.compile(
            "(?i)\\b(" + SENSITIVE_KEYS + ")\\s*([=:])\\s*[^\\s\"',;)\\]}]+");
    private static final Pattern BCRYPT_PATTERN = Pattern.compile("\\$2[abxy]\\$\\d{2}\\$[./A-Za-z0-9]{53}");
    private static final Pattern HEX_DIGEST_64_PATTERN = Pattern.compile("\\b[0-9a-fA-F]{64}\\b");

    private LogSanitizer() {
    }

    public static String sanitize(String raw) {
        if (raw == null || raw.isBlank()) {
            return "";
        }
        String sanitized = CONTROL_CHARS.matcher(raw).replaceAll(" ").strip();
        sanitized = BEARER_PATTERN.matcher(sanitized).replaceAll("$1[REDACTED]");
        sanitized = COOKIE_TOKEN_PATTERN.matcher(sanitized).replaceAll("$1[REDACTED]");
        sanitized = PW_CHANGE_HEADER_PATTERN.matcher(sanitized).replaceAll("$1[REDACTED]");
        sanitized = JSON_KV_PATTERN.matcher(sanitized).replaceAll("$1[REDACTED]$3");
        sanitized = QUOTED_KV_PATTERN.matcher(sanitized).replaceAll("$1$2$3[REDACTED]$3");
        sanitized = PLAIN_KV_PATTERN.matcher(sanitized).replaceAll("$1$2[REDACTED]");
        sanitized = BCRYPT_PATTERN.matcher(sanitized).replaceAll("[REDACTED_HASH]");
        sanitized = HEX_DIGEST_64_PATTERN.matcher(sanitized).replaceAll("[REDACTED_DIGEST]");
        if (sanitized.length() > MAX_MESSAGE_LENGTH) {
            return sanitized.substring(0, MAX_MESSAGE_LENGTH) + "...(truncated)";
        }
        return sanitized;
    }

    public static String firstAppFrame(Throwable ex) {
        if (ex == null) {
            return "none";
        }
        for (StackTraceElement frame : ex.getStackTrace()) {
            String className = frame.getClassName();
            if (className.startsWith("cn.learnloop.")) {
                int lastDot = className.lastIndexOf('.');
                String simpleName = lastDot >= 0 ? className.substring(lastDot + 1) : className;
                return simpleName + "." + frame.getMethodName() + ":" + frame.getLineNumber();
            }
        }
        return "none";
    }
}
