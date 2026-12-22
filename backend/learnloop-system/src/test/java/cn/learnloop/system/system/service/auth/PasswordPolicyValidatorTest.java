package cn.learnloop.system.system.service.auth;

import cn.learnloop.common.exception.ServiceException;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;

class PasswordPolicyValidatorTest {

    private final PasswordPolicyValidator validator = new PasswordPolicyValidator();
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);

    @Test
    void acceptsValidAsciiSpacesAndChineseBoundaryPasswords() {
        String currentHash = encoder.encode("OldTemporaryPass-2026!");
        assertDoesNotThrow(() -> validator.validate("my safe phrase 2026", "T10001", currentHash, encoder));
        // Exactly 24 Chinese characters = 72 UTF-8 bytes
        String chinese24 = "一二三四五六七八九十甲乙丙丁戊己庚辛壬癸子丑寅卯";
        assertDoesNotThrow(() -> validator.validate(chinese24, "T10001", currentHash, encoder));
    }

    @Test
    void rejectsTooShortOver72Utf8BytesWeakSameAsUsernameOrCurrentPassword() {
        String currentHash = encoder.encode("CurrentLongPassword-2026!");
        // 14 chars
        assertThrows(ServiceException.class, () -> validator.validate("1234567890abcd", "user01", currentHash, encoder));
        // 25 Chinese chars = 75 UTF-8 bytes > 72
        String chinese25 = "一二三四五六七八九十甲乙丙丁戊己庚辛壬癸子丑寅卯辰";
        assertThrows(ServiceException.class, () -> validator.validate(chinese25, "user01", currentHash, encoder));
        // Common weak & repeated
        assertThrows(ServiceException.class, () -> validator.validate("password1234567", "user01", currentHash, encoder));
        assertThrows(ServiceException.class, () -> validator.validate("aaaaaaaaaaaaaaa", "user01", currentHash, encoder));
        // Same as username
        assertThrows(ServiceException.class, () -> validator.validate("StudentName2026", "studentname2026", currentHash, encoder));
        // Same as current password
        assertThrows(ServiceException.class, () -> validator.validate("CurrentLongPassword-2026!", "user01", currentHash, encoder));
    }
}
