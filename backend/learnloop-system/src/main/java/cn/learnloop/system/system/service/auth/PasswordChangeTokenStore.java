package cn.learnloop.system.system.service.auth;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.config.RedisConfig;
import cn.learnloop.system.system.domain.enums.ClientType;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.redisson.api.RBucket;
import org.redisson.api.RedissonClient;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;

import java.time.Duration;

/**
 * 强制改密受限凭据存储（仅存 Redis，TTL 10 分钟，按摘要绑定用户、终端与凭据版本）。
 * <p>Redis 不可用时严格拒绝（503 fail-closed）。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PasswordChangeTokenStore {

    private static final String DEFAULT_KEY_PREFIX = "learnloop:";
    private static final String KEY_SUFFIX = "auth:pwchg:";

    private final RedissonClient redissonClient;
    private final OpaqueTokenService tokenService;
    private final AuthProperties properties;
    private final ObjectMapper objectMapper;
    private final RedisConfig.RedisProperties redisProperties;

    public String getKeyPrefix() {
        String prefix = redisProperties.getKeyPrefix();
        return (prefix == null || prefix.isBlank()) ? DEFAULT_KEY_PREFIX : prefix;
    }

    public String tokenKeyByHash(String hashHex) {
        return getKeyPrefix() + KEY_SUFFIX + hashHex;
    }

    public IssuedToken issue(Long userId, ClientType clientType, Long credentialVersion) {
        String rawToken = tokenService.generateToken();
        String hashHex = tokenService.sha256Hex(rawToken);
        Duration ttl = properties.getPasswordChangeTokenTtl();
        Record record = new Record(userId, clientType.getCode(), credentialVersion);
        try {
            RBucket<String> bucket = redissonClient.getBucket(tokenKeyByHash(hashHex));
            bucket.set(objectMapper.writeValueAsString(record), ttl);
            return new IssuedToken(rawToken, ttl.getSeconds());
        } catch (Exception ex) {
            log.warn("[pwchg][redis unavailable on issue err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    public Record peek(String rawToken, ClientType expectedClientType) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_TOKEN_INVALID);
        }
        String hashHex = tokenService.sha256Hex(rawToken.strip());
        try {
            RBucket<String> bucket = redissonClient.getBucket(tokenKeyByHash(hashHex));
            String json = bucket.get();
            if (json == null || json.isBlank()) {
                throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_TOKEN_INVALID);
            }
            Record record = objectMapper.readValue(json, Record.class);
            if (!expectedClientType.getCode().equals(record.getClientType())) {
                throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_TOKEN_INVALID);
            }
            return record;
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[pwchg][redis unavailable on peek err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    /**
     * 原子性消费受限凭据（仅在终端类型匹配时删除，并发重复提交仅一次成功）。
     */
    public Record consumeAtomic(String rawToken, ClientType expectedClientType) {
        if (rawToken == null || rawToken.isBlank()) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_TOKEN_INVALID);
        }
        String hashHex = tokenService.sha256Hex(rawToken.strip());
        try {
            RBucket<String> bucket = redissonClient.getBucket(tokenKeyByHash(hashHex));
            String existingJson = bucket.get();
            if (existingJson == null || existingJson.isBlank()) {
                throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_TOKEN_INVALID);
            }
            Record existing = objectMapper.readValue(existingJson, Record.class);
            // 先校验终端类型再删除，避免跨端越权请求误删合法凭据
            if (!expectedClientType.getCode().equals(existing.getClientType())) {
                throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_TOKEN_INVALID);
            }
            String consumedJson = bucket.getAndDelete();
            if (consumedJson == null || consumedJson.isBlank()) {
                throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_TOKEN_INVALID);
            }
            Record record = objectMapper.readValue(consumedJson, Record.class);
            if (!expectedClientType.getCode().equals(record.getClientType())) {
                throw new ServiceException(AuthErrorCodeConstants.PASSWORD_CHANGE_TOKEN_INVALID);
            }
            return record;
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            log.warn("[pwchg][redis unavailable on consume err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    public record IssuedToken(String rawToken, long expiresInSeconds) {
    }

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Record {
        private Long userId;
        private String clientType;
        private Long credentialVersion;
    }
}
