package cn.learnloop.system.course.service.invitation;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.HexFormat;
import java.util.Locale;

/**
 * 课程邀请码生成、规范化、展示掩码与 HMAC-SHA256 校验值计算器。
 * <p>使用 31 位无歧义字符集（排除 0/O/1/I/L）生成 8 位大写码；数据库仅保存不可逆 HMAC 校验值与掩码。</p>
 */
@Component
@RequiredArgsConstructor
public class CourseInvitationCodeCodec {

    private static final String ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";
    private static final int CODE_LENGTH = 8;
    private static final String HMAC_ALGORITHM = "HmacSHA256";
    private static final String DOMAIN_PREFIX = "learnloop:course-invitation:v1:";

    private final SecureRandom secureRandom = new SecureRandom();
    private final CourseInvitationProperties properties;

    public String generateCode() {
        StringBuilder sb = new StringBuilder(CODE_LENGTH);
        for (int i = 0; i < CODE_LENGTH; i++) {
            sb.append(ALPHABET.charAt(secureRandom.nextInt(ALPHABET.length())));
        }
        return sb.toString();
    }

    public String normalize(String rawCode) {
        if (rawCode == null) {
            return "";
        }
        return rawCode.strip().toUpperCase(Locale.ROOT);
    }

    public boolean isValidFormat(String normalizedCode) {
        if (normalizedCode == null || normalizedCode.length() != CODE_LENGTH) {
            return false;
        }
        for (int i = 0; i < CODE_LENGTH; i++) {
            if (ALPHABET.indexOf(normalizedCode.charAt(i)) < 0) {
                return false;
            }
        }
        return true;
    }

    public String mask(String normalizedCode) {
        if (!isValidFormat(normalizedCode)) {
            throw new IllegalArgumentException("Invalid invitation code format");
        }
        return normalizedCode.substring(0, 2) + "****" + normalizedCode.substring(CODE_LENGTH - 2);
    }

    public String computeVerifier(String normalizedCode) {
        String secret = properties.getVerifierSecret();
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("learnloop.course.invitation.verifier-secret must not be blank");
        }
        try {
            Mac mac = Mac.getInstance(HMAC_ALGORITHM);
            SecretKeySpec keySpec = new SecretKeySpec(secret.strip().getBytes(StandardCharsets.UTF_8), HMAC_ALGORITHM);
            mac.init(keySpec);
            byte[] digest = mac.doFinal((DOMAIN_PREFIX + normalizedCode).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("Failed to compute invitation verifier", ex);
        }
    }
}
