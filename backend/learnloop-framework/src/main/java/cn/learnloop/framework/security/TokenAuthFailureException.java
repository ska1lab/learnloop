package cn.learnloop.framework.security;

import cn.learnloop.common.exception.ErrorCode;
import lombok.Getter;

/**
 * 令牌校验失败异常，携带精确错误码（如 100001/100002/100003/503）。
 */
@Getter
public class TokenAuthFailureException extends RuntimeException {

    private final ErrorCode errorCode;
    private final int httpStatus;

    public TokenAuthFailureException(ErrorCode errorCode, int httpStatus) {
        super(errorCode.msg());
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
    }

    public TokenAuthFailureException(ErrorCode errorCode) {
        this(errorCode, 401);
    }
}
