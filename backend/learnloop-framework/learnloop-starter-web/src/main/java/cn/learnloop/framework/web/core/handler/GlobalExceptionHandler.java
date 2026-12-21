package cn.learnloop.framework.web.core.handler;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.common.pojo.CommonResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

/**
 * 全局异常处理器：统一转为 {@link CommonResult}，避免泄漏堆栈、SQL 或内部细节。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(ServiceException.class)
    public CommonResult<Void> handleServiceException(ServiceException ex, HttpServletRequest request) {
        log.warn("[serviceException][uri={} code={} msg={}]", request.getRequestURI(), ex.getCode(), ex.getMessage());
        return CommonResult.error(ex);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public CommonResult<Void> handleMethodArgumentNotValid(MethodArgumentNotValidException ex) {
        FieldError fieldError = ex.getBindingResult().getFieldError();
        String msg = fieldError != null ? fieldError.getDefaultMessage() : GlobalErrorCodeConstants.BAD_REQUEST.msg();
        return CommonResult.error(GlobalErrorCodeConstants.BAD_REQUEST, msg);
    }

    @ExceptionHandler(BindException.class)
    public CommonResult<Void> handleBindException(BindException ex) {
        FieldError fieldError = ex.getFieldError();
        String msg = fieldError != null ? fieldError.getDefaultMessage() : GlobalErrorCodeConstants.BAD_REQUEST.msg();
        return CommonResult.error(GlobalErrorCodeConstants.BAD_REQUEST, msg);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public CommonResult<Void> handleConstraintViolation(ConstraintViolationException ex) {
        ConstraintViolation<?> violation = ex.getConstraintViolations().stream().findFirst().orElse(null);
        String msg = violation != null ? violation.getMessage() : GlobalErrorCodeConstants.BAD_REQUEST.msg();
        return CommonResult.error(GlobalErrorCodeConstants.BAD_REQUEST, msg);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public CommonResult<Void> handleMissingParameter(MissingServletRequestParameterException ex) {
        return CommonResult.error(GlobalErrorCodeConstants.BAD_REQUEST, "请求参数缺失: " + ex.getParameterName());
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public CommonResult<Void> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return CommonResult.error(GlobalErrorCodeConstants.BAD_REQUEST, "请求参数类型错误: " + ex.getName());
    }

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public CommonResult<Void> handleMethodNotSupported(HttpRequestMethodNotSupportedException ex) {
        return CommonResult.error(GlobalErrorCodeConstants.METHOD_NOT_ALLOWED, "请求方法不正确: " + ex.getMethod());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public CommonResult<Void> handleNoResourceFound(NoResourceFoundException ex) {
        return CommonResult.error(GlobalErrorCodeConstants.NOT_FOUND, "请求地址不存在");
    }

    @ExceptionHandler(Exception.class)
    public CommonResult<Void> handleUnexpectedException(Exception ex, HttpServletRequest request) {
        log.error("[unexpectedException][uri={}]", request.getRequestURI(), ex);
        return CommonResult.error(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR);
    }
}
