package cn.learnloop.system.system.service.auth;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AuthErrorCodeConstants;
import cn.learnloop.system.system.service.UsernameNormalizer;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;

/**
 * M1 正式密码策略校验器（严格对齐 docs/subsystems/auth-security.md）：
 * <ul>
 *   <li>至少 15 个 Unicode 字符（码点）；</li>
 *   <li>UTF-8 编码最多 72 字节（拒绝超限输入，不截断）；</li>
 *   <li>拦截常见弱密码、单一重复字符、与登录名相同、与当前密码相同；</li>
 *   <li>允许中文、空格、粘贴与密码管理器，不强制字符组合。</li>
 * </ul>
 */
@Component
public class PasswordPolicyValidator {

    public static final int MIN_CODE_POINTS = 15;
    public static final int MAX_UTF8_BYTES = 72;

    private static final Set<String> COMMON_WEAK_PASSWORDS = Set.of(
            "123456789012345",
            "1234567890123456",
            "012345678901234",
            "password1234567",
            "password12345678",
            "qwertyuiop12345",
            "qwertyuiopasdfg",
            "admin1234567890",
            "administrator12",
            "learnloop123456",
            "welcome12345678",
            "letmein12345678",
            "iloveyou1234567"
    );

    public void validate(String newPassword,
                         String username,
                         String currentPasswordHash,
                         PasswordEncoder passwordEncoder) {
        if (newPassword == null || newPassword.isEmpty()) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION, "新密码不能为空");
        }

        int codePoints = newPassword.codePointCount(0, newPassword.length());
        if (codePoints < MIN_CODE_POINTS) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION,
                    "新密码至少需要 15 个字符");
        }

        int utf8Bytes = newPassword.getBytes(StandardCharsets.UTF_8).length;
        if (utf8Bytes > MAX_UTF8_BYTES) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION,
                    "新密码 UTF-8 编码不能超过 72 字节");
        }

        if (isAllSameCodePoint(newPassword)) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION,
                    "新密码不能为单一重复字符");
        }

        String lower = newPassword.toLowerCase(Locale.ROOT);
        if (COMMON_WEAK_PASSWORDS.contains(lower)) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION,
                    "新密码过于常见，请更换更安全的密码");
        }

        String normUsername = UsernameNormalizer.normalizeForLookup(username);
        if (!normUsername.isEmpty() && lower.strip().equals(normUsername)) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION,
                    "新密码不能与登录名相同");
        }

        if (currentPasswordHash != null && passwordEncoder != null
                && passwordEncoder.matches(newPassword, currentPasswordHash)) {
            throw new ServiceException(AuthErrorCodeConstants.PASSWORD_POLICY_VIOLATION,
                    "新密码不能与当前密码相同");
        }
    }

    private static boolean isAllSameCodePoint(String value) {
        int first = value.codePointAt(0);
        int idx = Character.charCount(first);
        while (idx < value.length()) {
            int cp = value.codePointAt(idx);
            if (cp != first) {
                return false;
            }
            idx += Character.charCount(cp);
        }
        return true;
    }
}
