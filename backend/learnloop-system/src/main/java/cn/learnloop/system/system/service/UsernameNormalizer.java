package cn.learnloop.system.system.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * 登录名统一规范化规则：去除首尾空白，保留前导零，按小写进行唯一性与查询比对。
 */
public final class UsernameNormalizer {

    public static final int MIN_LENGTH = 3;
    public static final int MAX_LENGTH = 64;
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[A-Za-z0-9._-]+$");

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

    /**
     * 校验并规范化待入库登录名：去除首尾空白，保留前导零与原始大小写。
     */
    public static String validateAndNormalizeForStorage(String raw) {
        String trimmed = trimPreservingLeadingZeros(raw);
        if (trimmed.isEmpty()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "登录名不能为空");
        }
        if (trimmed.length() < MIN_LENGTH || trimmed.length() > MAX_LENGTH) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "登录名长度须在 3 到 64 个字符之间");
        }
        if (!USERNAME_PATTERN.matcher(trimmed).matches() || isAllDots(trimmed)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                    "登录名仅支持字母、数字、点、下划线和短横线，且不能全为点");
        }
        return trimmed;
    }

    private static boolean isAllDots(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) != '.') {
                return false;
            }
        }
        return true;
    }
}
