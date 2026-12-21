package cn.learnloop.framework.common.exception;

import java.io.Serializable;

/**
 * 错误码对象。
 *
 * <p>通用错误码见 {@link cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants}，
 * 业务错误码按模块分段（如 system 1_001_000_000、infra 1_002_000_000、course 1_003_000_000、ai 1_004_000_000）。
 */
public record ErrorCode(Integer code, String msg) implements Serializable {
}
