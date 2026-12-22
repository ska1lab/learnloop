package cn.learnloop.web;

import cn.learnloop.web.support.TestRedisClientFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.redisson.config.Config;
import org.redisson.config.SingleServerConfig;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link TestRedisClientFactory} 纯单元测试（无需连接真实 Redis）。
 */
class TestRedisClientFactoryTest {

    @Test
    void buildsDefaultConfigWhenEnvIsEmpty() {
        Config config = TestRedisClientFactory.buildConfig(Map.of());
        SingleServerConfig server = config.useSingleServer();

        assertEquals("redis://127.0.0.1:6379", server.getAddress());
        assertEquals(0, server.getDatabase());
        assertNull(server.getPassword());
    }

    @Test
    void appliesNonDefaultHostPortAndDatabase() {
        Config config = TestRedisClientFactory.buildConfig(Map.of(
                "REDIS_HOST", "redis.internal",
                "REDIS_PORT", "6380",
                "REDIS_DATABASE", "3"
        ));
        SingleServerConfig server = config.useSingleServer();

        assertEquals("redis://redis.internal:6380", server.getAddress());
        assertEquals(3, server.getDatabase());
        assertNull(server.getPassword());
    }

    @Test
    void appliesPasswordOnlyWhenPresentAndNonBlank() {
        String samplePassword = "test-secret-value";
        Config config = TestRedisClientFactory.buildConfig(Map.of(
                "SPRING_DATA_REDIS_PASSWORD", samplePassword
        ));
        SingleServerConfig server = config.useSingleServer();

        assertNotNull(server.getPassword(), "Configured Redis password must be applied");
        assertTrue(samplePassword.equals(server.getPassword()), "Configured Redis password did not match expected value");
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "\t"})
    void omitsPasswordWhenMissingEmptyOrBlank(String password) {
        Map<String, String> env = new HashMap<>();
        env.put("SPRING_DATA_REDIS_PASSWORD", password);

        Config config = TestRedisClientFactory.buildConfig(env);
        SingleServerConfig server = config.useSingleServer();

        assertNull(server.getPassword());
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-a-port", "0", "-1", "65536"})
    void rejectsInvalidPort(String port) {
        assertThrows(IllegalArgumentException.class,
                () -> TestRedisClientFactory.buildConfig(Map.of("REDIS_PORT", port)));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-a-db", "-1", "-5"})
    void rejectsInvalidDatabase(String db) {
        assertThrows(IllegalArgumentException.class,
                () -> TestRedisClientFactory.buildConfig(Map.of("REDIS_DATABASE", db)));
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"   ", "*", "learnloop:", "  learnloop:", "learnloop:it:t02", "learnloop:it:*:"})
    void clearPrefixRejectsUnsafePrefixes(String prefix) {
        assertThrows(IllegalArgumentException.class, () -> TestRedisClientFactory.clearPrefix(prefix));
    }

    @Test
    void validatePrefixAcceptsScopedTestPrefix() {
        assertDoesNotThrow(() -> TestRedisClientFactory.validatePrefix("learnloop:it:t02:abcdef0123:"));
    }
}
