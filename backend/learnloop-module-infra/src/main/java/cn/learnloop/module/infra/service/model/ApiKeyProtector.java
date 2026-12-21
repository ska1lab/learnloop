package cn.learnloop.module.infra.service.model;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.module.infra.enums.InfraErrorCodeConstants;
import org.springframework.util.StringUtils;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;

/**
 * AI 模型 API Key 加密与脱敏工具（AES-256-GCM，密钥仅通过环境变量 LEARNLOOP_CRYPTO_KEY 注入）。
 */
public class ApiKeyProtector {

    private static final int GCM_IV_LENGTH = 12;
    private static final int GCM_TAG_BITS = 128;
    private static final SecureRandom RANDOM = new SecureRandom();

    private final SecretKeySpec secretKey;

    public ApiKeyProtector(String rawSecret) {
        if (StringUtils.hasText(rawSecret)) {
            this.secretKey = deriveKey(rawSecret);
        } else {
            this.secretKey = null;
        }
    }

    public String encrypt(String plainApiKey) {
        if (!StringUtils.hasText(plainApiKey)) {
            return "";
        }
        if (secretKey == null) {
            throw new ServiceException(InfraErrorCodeConstants.AI_MODEL_CRYPTO_KEY_MISSING);
        }
        try {
            byte[] iv = new byte[GCM_IV_LENGTH];
            RANDOM.nextBytes(iv);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, secretKey, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] ciphertext = cipher.doFinal(plainApiKey.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + ciphertext.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(ciphertext, 0, combined, iv.length, ciphertext.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to encrypt API key", ex);
        }
    }

    public static String mask(String plainApiKey) {
        if (!StringUtils.hasText(plainApiKey)) {
            return "";
        }
        int len = plainApiKey.length();
        if (len <= 8) {
            return "****";
        }
        return plainApiKey.substring(0, 3) + "****" + plainApiKey.substring(len - 4);
    }

    private static SecretKeySpec deriveKey(String rawSecret) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(rawSecret.getBytes(StandardCharsets.UTF_8));
            return new SecretKeySpec(hash, "AES");
        } catch (Exception ex) {
            throw new IllegalStateException("Failed to derive AES key", ex);
        }
    }
}
