package cn.learnloop.module.system.enums;

import cn.learnloop.framework.common.exception.ErrorCode;

/**
 * system 模块错误码（分段：1_001_000_000 – 1_001_999_999）。
 */
public interface SystemErrorCodeConstants {

    // ========== 认证与 Token 1_001_001_xxx ==========
    ErrorCode AUTH_LOGIN_BAD_CREDENTIALS = new ErrorCode(1_001_001_000, "账号或密码不正确");
    ErrorCode AUTH_LOGIN_USER_DISABLED = new ErrorCode(1_001_001_001, "账号已被禁用");
    ErrorCode AUTH_REFRESH_TOKEN_INVALID = new ErrorCode(1_001_001_002, "刷新令牌无效或已过期");
    ErrorCode AUTH_ACCESS_TOKEN_INVALID = new ErrorCode(1_001_001_003, "访问令牌无效或已过期");

    // ========== 用户 1_001_002_xxx ==========
    ErrorCode USER_NOT_EXISTS = new ErrorCode(1_001_002_000, "用户不存在");
    ErrorCode USER_USERNAME_EXISTS = new ErrorCode(1_001_002_001, "用户名已存在");
    ErrorCode USER_TYPE_INVALID = new ErrorCode(1_001_002_002, "用户类型不合法");

    // ========== 院系与班级 1_001_003_xxx ==========
    ErrorCode DEPT_NOT_EXISTS = new ErrorCode(1_001_003_000, "院系不存在");
    ErrorCode CLASS_NOT_EXISTS = new ErrorCode(1_001_003_001, "班级不存在");

    // ========== 角色与权限 1_001_004_xxx ==========
    ErrorCode ROLE_NOT_EXISTS = new ErrorCode(1_001_004_000, "角色不存在");
    ErrorCode ROLE_CODE_EXISTS = new ErrorCode(1_001_004_001, "角色编码已存在");
}
