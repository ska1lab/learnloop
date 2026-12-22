package cn.learnloop.common.exception;

import java.io.Serializable;

/**
 * 错误码对象。
 *
 * <p>通用错误码见 {@link cn.learnloop.common.exception.enums.GlobalErrorCodeConstants}，
 * 业务错误码采用六位分段（认证 100xxx、用户 101xxx、权限 102xxx、课程 200xxx、资料 300xxx、智能体 400xxx）。
 */
public record ErrorCode(Integer code, String msg) implements Serializable {
}
