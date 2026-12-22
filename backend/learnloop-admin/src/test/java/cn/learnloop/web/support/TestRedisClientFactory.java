package cn.learnloop.web.support;

import org.redisson.Redisson;
import org.redisson.api.RedissonClient;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;

import java.util.Map;
import java.util.Objects;

/**
 * 集成测试专用 Redisson 客户端工厂，严格对齐运行期 {@code application.yaml} 的环境变量语义。
 * <p>支持的环境变量：</p>
 * <ul>
 *     <li>{@code REDIS_HOST}（默认 {@code 127.0.0.1}）</li>
 *     <li>{@code REDIS_PORT}（默认 {@code 6379}，整数且范围 1..65535）</li>
 *     <li>{@code REDIS_DATABASE}（默认 {@code 0}，非负整数）</li>
 *     <li>{@code SPRING_DATA_REDIS_PASSWORD}（可选；仅在非 null 且非空白时调用 {@code setPassword}，
 *     避免 Redisson 4.8.0 对空串触发 {@code AUTH}）</li>
 * </ul>
 */
public final class TestRedisClientFactory {

    public static final String DEFAULT_HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 6379;
    public static final int DEFAULT_DATABASE = 0;

    static final String ENV_HOST = "REDIS_HOST";
    static final String ENV_PORT = "REDIS_PORT";
    static final String ENV_DATABASE = "REDIS_DATABASE";
    static final String ENV_PASSWORD = "SPRING_DATA_REDIS_PASSWORD";

    private TestRedisClientFactory() {
    }

    /**
     * 使用当前进程环境变量构建 Redisson {@link Config}。
     */
    public static Config buildConfig() {
        return buildConfig(System.getenv());
    }

    /**
     * 基于给定的环境变量映射构建 Redisson 单机 {@link Config}（纯函数，便于单元测试）。
     */
    public static Config buildConfig(Map<String, String> env) {
        Objects.requireNonNull(env, "env must not be null");

        String host = nonBlankOrDefault(env.get(ENV_HOST), DEFAULT_HOST);
        int port = parseIntInRange(env.get(ENV_PORT), DEFAULT_PORT, 1, 65535, ENV_PORT);
        int database = parseIntInRange(env.get(ENV_DATABASE), DEFAULT_DATABASE, 0, Integer.MAX_VALUE, ENV_DATABASE);
        String password = env.get(ENV_PASSWORD);

        Config config = new Config();
        SingleServerConfig server = config.useSingleServer()
                .setAddress("redis://" + host + ":" + port)
                .setDatabase(database);
        if (password != null && !password.isBlank()) {
            server.setPassword(password);
        }
        return config;
    }

    /**
     * 创建与当前运行期环境变量对齐的 {@link RedissonClient}。
     */
    public static RedissonClient create() {
        return Redisson.create(buildConfig(System.getenv()));
    }

    /**
     * 安全清理指定测试前缀下的 Redis 键。
     * <p>严禁调用 {@code flushdb}/{@code flushall}，并拒绝空串、通配符、缺少冒号结尾或全局命名空间 {@code learnloop:}。</p>
     */
    public static void clearPrefix(String prefix) {
        validatePrefix(prefix);
        RedissonClient client = create();
        try {
            client.getKeys().deleteByPattern(prefix + "*");
        } finally {
            client.shutdown();
        }
    }

    /**
     * 校验待清理的 Redis 前缀是否满足隔离与防误删约束。
     */
    public static void validatePrefix(String prefix) {
        if (prefix == null || prefix.isBlank()) {
            throw new IllegalArgumentException("Redis cleanup prefix must not be null or blank");
        }
        String trimmed = prefix.trim();
        if ("*".equals(trimmed) || prefix.indexOf('*') >= 0) {
            throw new IllegalArgumentException("Redis cleanup prefix must not contain wildcard '*'");
        }
        if (!prefix.endsWith(":")) {
            throw new IllegalArgumentException("Redis cleanup prefix must end with ':'");
        }
        if ("learnloop:".equals(trimmed)) {
            throw new IllegalArgumentException("Refusing to wipe global namespace 'learnloop:'");
        }
    }

    private static String nonBlankOrDefault(String value, String fallback) {
        return (value == null || value.isBlank()) ? fallback : value.trim();
    }

    private static int parseIntInRange(String raw, int fallback, int min, int max, String envName) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        int parsed;
        try {
            parsed = Integer.parseInt(raw.trim());
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Invalid integer value for " + envName + ": " + raw.trim(), ex);
        }
        if (parsed < min || parsed > max) {
            throw new IllegalArgumentException(
                    "Value out of range [" + min + ", " + max + "] for " + envName + ": " + parsed);
        }
        return parsed;
    }
}
