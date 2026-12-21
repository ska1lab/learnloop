package cn.learnloop.framework.common.exception.enums;

import cn.learnloop.framework.common.exception.ErrorCode;

/**
 * 全局错误码常量（与 docs/subsystems/api-contract.md 保持一致）。
 */
public interface GlobalErrorCodeConstants {

    ErrorCode SUCCESS = new ErrorCode(0, "成功");

    // ========== 客户端错误段 ==========
    ErrorCode BAD_REQUEST = new ErrorCode(400, "请求参数不正确");
    ErrorCode UNAUTHORIZED = new ErrorCode(401, "账号未登录");
    ErrorCode FORBIDDEN = new ErrorCode(403, "没有该操作权限");
    ErrorCode NOT_FOUND = new ErrorCode(404, "请求未找到");
    ErrorCode METHOD_NOT_ALLOWED = new ErrorCode(405, "请求方法不正确");
    ErrorCode TOO_MANY_REQUESTS = new ErrorCode(429, "请求过于频繁，请稍后重试");

    // ========== 服务端错误段 ==========
    ErrorCode INTERNAL_SERVER_ERROR = new ErrorCode(500, "系统异常");
    ErrorCode NOT_IMPLEMENTED = new ErrorCode(501, "功能未实现或未开启");
    ErrorCode SERVICE_UNAVAILABLE = new ErrorCode(503, "服务暂不可用");

    // ========== 自定义通用错误 ==========
    ErrorCode UNKNOWN = new ErrorCode(999, "未知错误");
}
