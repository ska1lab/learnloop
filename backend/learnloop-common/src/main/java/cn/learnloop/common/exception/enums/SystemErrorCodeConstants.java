package cn.learnloop.common.exception.enums;

import cn.learnloop.common.exception.ErrorCode;

/**
 * M1 用户管理六位业务错误码（101xxx，严格对齐 docs/subsystems/api-contract.md）。
 * <p>101001（USERNAME_EXISTS）与 101002（OLD_PASSWORD_WRONG）已定义于 {@link AuthErrorCodeConstants}。</p>
 */
public interface SystemErrorCodeConstants {

    ErrorCode USER_NOT_FOUND = new ErrorCode(101003, "用户不存在");
}
