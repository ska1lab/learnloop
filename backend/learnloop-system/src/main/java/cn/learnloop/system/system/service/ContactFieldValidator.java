package cn.learnloop.system.system.service;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;

import java.util.regex.Pattern;

/**
 * 联系方式（手机号、邮箱）统一规范化与校验工具（个人中心与用户管理共用）。
 */
public final class ContactFieldValidator {

    public static final int MAX_MOBILE_LENGTH = 11;
    public static final int MAX_EMAIL_LENGTH = 254;
    public static final Pattern MOBILE_PATTERN = Pattern.compile("^1[3-9]\\d{9}$");
    public static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^(?!.*\\.\\.)[A-Za-z0-9._%+-]+@(?:[A-Za-z0-9](?:[A-Za-z0-9-]*[A-Za-z0-9])?\\.)+[A-Za-z]{2,}$"
    );

    private ContactFieldValidator() {
    }

    public static String normalizeAndValidateMobile(String raw) {
        return normalizeAndValidate(raw, MAX_MOBILE_LENGTH, MOBILE_PATTERN, "手机号格式不正确");
    }

    public static String normalizeAndValidateEmail(String raw) {
        return normalizeAndValidate(raw, MAX_EMAIL_LENGTH, EMAIL_PATTERN, "邮箱格式不正确");
    }

    private static String normalizeAndValidate(String raw, int maxLength, Pattern pattern, String errorMessage) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > maxLength || !pattern.matcher(trimmed).matches()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, errorMessage);
        }
        return trimmed;
    }
}
