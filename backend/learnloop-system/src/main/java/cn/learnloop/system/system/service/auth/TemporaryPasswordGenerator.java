package cn.learnloop.system.system.service.auth;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/**
 * 20 位高强度无歧义随机临时密码生成器（供开户、批量导入、管理员重置复用）。
 * <p>排除易混淆字符（0/O/o、1/I/l），不含表格公式触发符号，保证至少包含 1 个大写、1 个小写与 1 个数字。</p>
 */
@Component
public class TemporaryPasswordGenerator {

    public static final int LENGTH = 20;
    public static final String UPPER = "ABCDEFGHJKLMNPQRSTUVWXYZ";
    public static final String LOWER = "abcdefghijkmnpqrstuvwxyz";
    public static final String DIGITS = "23456789";
    public static final String ALL = UPPER + LOWER + DIGITS;

    private final SecureRandom secureRandom = new SecureRandom();

    public String generate() {
        char[] chars = new char[LENGTH];
        chars[0] = randomChar(UPPER);
        chars[1] = randomChar(LOWER);
        chars[2] = randomChar(DIGITS);
        for (int i = 3; i < LENGTH; i++) {
            chars[i] = randomChar(ALL);
        }
        // Fisher-Yates 洗牌，消除固定位置类别分布
        for (int i = LENGTH - 1; i > 0; i--) {
            int j = secureRandom.nextInt(i + 1);
            char tmp = chars[i];
            chars[i] = chars[j];
            chars[j] = tmp;
        }
        return new String(chars);
    }

    private char randomChar(String alphabet) {
        return alphabet.charAt(secureRandom.nextInt(alphabet.length()));
    }
}
