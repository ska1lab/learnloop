package cn.learnloop.framework.common.exception;

import lombok.Getter;

/**
 * 业务逻辑异常。
 */
@Getter
public class ServiceException extends RuntimeException {

    private final Integer code;
    private final String message;

    public ServiceException(ErrorCode errorCode) {
        this(errorCode.code(), errorCode.msg());
    }

    public ServiceException(ErrorCode errorCode, String message) {
        this(errorCode.code(), message);
    }

    public ServiceException(Integer code, String message) {
        super(message);
        this.code = code;
        this.message = message;
    }
}
