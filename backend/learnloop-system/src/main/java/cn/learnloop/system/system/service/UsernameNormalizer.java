package cn.learnloop.system.system.service;

import java.util.Locale;

/**
 * 登录名统一规范化规则：去除首尾空白，保留前导零，按小写进行唯一性与查询比对。
 */
public final class UsernameNormalizer {

    private UsernameNormalizer() {
    }

    public static String trimPreservingLeadingZeros(String raw) {
        if (raw == null) {
            return "";
        }
        return raw.strip();
    }

    public static String normalizeForLookup(String raw) {
        return trimPreservingLeadingZeros(raw).toLowerCase(Locale.ROOT);
    }
}
