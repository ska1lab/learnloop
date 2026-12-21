package cn.learnloop.framework.common.pojo;

import cn.learnloop.framework.common.exception.ErrorCode;
import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants;
import lombok.Data;

import java.io.Serializable;
import java.util.Objects;

/**
 * 统一 REST 响应结果。
 *
 * @param <T> 响应数据类型
 */
@Data
public class CommonResult<T> implements Serializable {

    private Integer code;
    private T data;
    private String msg;

    public static <T> CommonResult<T> success(T data) {
        CommonResult<T> result = new CommonResult<>();
        result.code = GlobalErrorCodeConstants.SUCCESS.code();
        result.data = data;
        result.msg = "";
        return result;
    }

    public static <T> CommonResult<T> success() {
        return success(null);
    }

    public static <T> CommonResult<T> error(Integer code, String message) {
        if (Objects.equals(GlobalErrorCodeConstants.SUCCESS.code(), code)) {
            throw new IllegalArgumentException("错误码不能为成功码 0");
        }
        CommonResult<T> result = new CommonResult<>();
        result.code = code;
        result.msg = message;
        return result;
    }

    public static <T> CommonResult<T> error(ErrorCode errorCode) {
        return error(errorCode.code(), errorCode.msg());
    }

    public static <T> CommonResult<T> error(ErrorCode errorCode, String message) {
        return error(errorCode.code(), message);
    }

    public static <T> CommonResult<T> error(ServiceException serviceException) {
        return error(serviceException.getCode(), serviceException.getMessage());
    }

    public boolean isSuccess() {
        return Objects.equals(code, GlobalErrorCodeConstants.SUCCESS.code());
    }
}
