package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.config.AiProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 模型 API Key 的 AES-256-GCM 保护组件。
 * <p>主密钥环来自 {@code learnloop.ai.security.master-keys}（{@code v2:<base64 32B>,v1:<base64 32B>}）；
 * 缺失、格式非法、重复版本或缺少当前 active 版本时整体关闭本能力，但绝不阻止应用启动，也不影响非 AI 功能。
 * 本类不在任何日志、异常消息、审计或响应中输出明文密钥或摘要。</p>
 */
@Slf4j
@Component
public class AiCredentialCipher {

    private static final String TRANSFORMATION = "AES/GCM/NoPadding";
    private static final int NONCE_BYTES = 12;
    private static final int TAG_BITS = 128;
    private static final int KEY_BYTES = 32;
    private static final int MAX_PLAINTEXT_LENGTH = 4096;
    private static final Pattern VERSION_PATTERN = Pattern.compile("[A-Za-z0-9._-]{1,16}");

    private final Map<String, SecretKeySpec> keyRing;
    private final String activeKeyVersion;
    private final boolean configured;
    private final SecureRandom secureRandom = new SecureRandom();

    @Autowired
    public AiCredentialCipher(AiProperties properties) {
        this(
                properties.getSecurity() != null ? properties.getSecurity().getMasterKeys() : null,
                properties.getSecurity() != null ? properties.getSecurity().getActiveKeyVersion() : null
        );
    }

    public AiCredentialCipher(String masterKeys, String activeKeyVersion) {
        ParsedRing parsed = parseRing(masterKeys, activeKeyVersion);
        this.keyRing = parsed.ring();
        this.activeKeyVersion = parsed.activeVersion();
        this.configured = parsed.configured();
        if (!configured) {
            log.warn("[ai][credential cipher unavailable: master key ring is missing or invalid]");
        }
    }

    public boolean isConfigured() {
        return configured;
    }

    public void requireConfigured() {
        if (!configured) {
            throw new AiCredentialUnavailableException();
        }
    }

    /**
     * 加密明文 API Key；AAD 绑定模型类型、配置 ID 与版本号，防止密文跨对象搬运。
     */
    public EncryptedCredential encrypt(String modelType, long configId, int versionNo, String plaintext) {
        if (!configured) {
            throw new AiCredentialUnavailableException();
        }
        String value = normalizePlaintext(plaintext);
        SecretKeySpec key = keyRing.get(activeKeyVersion);
        if (key == null) {
            throw new AiCredentialUnavailableException();
        }
        try {
            byte[] nonce = new byte[NONCE_BYTES];
            secureRandom.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonce));
            cipher.updateAAD(aad(modelType, configId, versionNo));
            byte[] ciphertext = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            Base64.Encoder encoder = Base64.getEncoder();
            return new EncryptedCredential(
                    encoder.encodeToString(ciphertext),
                    encoder.encodeToString(nonce),
                    activeKeyVersion,
                    mask(value)
            );
        } catch (Exception ex) {
            throw new AiCredentialUnavailableException();
        }
    }

    /**
     * 为沿用旧凭据的新版本重建密文：在组件内部解密旧 AAD 绑定密文并以当前 active 主密钥、新版本号 AAD 重新加密。
     * <p>明文不离开本组件，不写日志/缓存/审计；旧密文因 AAD 包含版本号不能直接跨版本搬运。</p>
     */
    public EncryptedCredential reencrypt(String modelType, long configId, int fromVersionNo, int toVersionNo,
                                         String ciphertext, String nonce, String keyVersion) {
        String plaintext = decrypt(modelType, configId, fromVersionNo, ciphertext, nonce, keyVersion);
        return encrypt(modelType, configId, toVersionNo, plaintext);
    }

    /**
     * 解密 API Key；任何失败（缺密钥版本、密文被篡改、nonce/AAD 不符）统一归还不可用异常。
     */
    public String decrypt(String modelType, long configId, int versionNo,
                          String ciphertext, String nonce, String keyVersion) {
        if (!configured || ciphertext == null || nonce == null || keyVersion == null) {
            throw new AiCredentialUnavailableException();
        }
        SecretKeySpec key = keyRing.get(keyVersion);
        if (key == null) {
            throw new AiCredentialUnavailableException();
        }
        try {
            byte[] nonceBytes = Base64.getDecoder().decode(nonce);
            if (nonceBytes.length != NONCE_BYTES) {
                throw new AiCredentialUnavailableException();
            }
            byte[] cipherBytes = Base64.getDecoder().decode(ciphertext);
            Cipher cipher = Cipher.getInstance(TRANSFORMATION);
            cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, nonceBytes));
            cipher.updateAAD(aad(modelType, configId, versionNo));
            byte[] plain = cipher.doFinal(cipherBytes);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (AiCredentialUnavailableException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new AiCredentialUnavailableException();
        }
    }

    public static String mask(String plaintext) {
        if (plaintext == null || plaintext.length() < 8) {
            return "****";
        }
        return "****" + plaintext.substring(plaintext.length() - 4);
    }

    private static String normalizePlaintext(String plaintext) {
        if (plaintext == null) {
            throw new AiCredentialUnavailableException();
        }
        String trimmed = plaintext.strip();
        if (trimmed.isEmpty() || trimmed.length() > MAX_PLAINTEXT_LENGTH) {
            throw new AiCredentialUnavailableException();
        }
        return trimmed;
    }

    private static byte[] aad(String modelType, long configId, int versionNo) {
        boolean validType = "CHAT".equals(modelType) || "EMBEDDING".equals(modelType);
        if (!validType || configId <= 0 || versionNo <= 0) {
            throw new AiCredentialUnavailableException();
        }
        return (modelType + ":" + configId + ":" + versionNo).getBytes(StandardCharsets.UTF_8);
    }

    private record ParsedRing(Map<String, SecretKeySpec> ring, String activeVersion, boolean configured) {
    }

    private static ParsedRing parseRing(String masterKeys, String activeKeyVersion) {
        if (masterKeys == null || masterKeys.isBlank()
                || activeKeyVersion == null || !VERSION_PATTERN.matcher(activeKeyVersion).matches()) {
            return invalidRing();
        }
        Map<String, SecretKeySpec> ring = new LinkedHashMap<>();
        String[] entries = masterKeys.split(",", -1);
        for (String rawEntry : entries) {
            String entry = rawEntry.strip();
            if (entry.isEmpty()) {
                return invalidRing();
            }
            int colon = entry.indexOf(':');
            if (colon <= 0 || colon == entry.length() - 1) {
                return invalidRing();
            }
            String version = entry.substring(0, colon);
            String encoded = entry.substring(colon + 1).strip();
            if (!VERSION_PATTERN.matcher(version).matches() || ring.containsKey(version)) {
                return invalidRing();
            }
            byte[] keyBytes;
            try {
                keyBytes = Base64.getDecoder().decode(encoded);
            } catch (IllegalArgumentException ex) {
                return invalidRing();
            }
            if (keyBytes.length != KEY_BYTES) {
                return invalidRing();
            }
            ring.put(version, new SecretKeySpec(keyBytes, "AES"));
        }
        if (!ring.containsKey(activeKeyVersion)) {
            return invalidRing();
        }
        return new ParsedRing(ring, activeKeyVersion, true);
    }

    private static ParsedRing invalidRing() {
        return new ParsedRing(Map.of(), "", false);
    }
}
