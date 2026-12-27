package cn.learnloop.framework.handler;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.common.pojo.CommonResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.regex.Pattern;

/**
 * 全局异常处理器：统一转为 {@link CommonResult}，避免泄漏堆栈、SQL 或内部细节。
 */
@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Pattern COURSE_IMPORT_URI = Pattern.compile(
            "^/api/web/courses/\\d+/(?:members/import|knowledge-points/import(?:-preview)?)$"
    );

    private static final Pattern MATERIAL_URI = Pattern.compile(
            "^/api/(?:web|mobile)/courses/\\d+/materials(?:/.*)?$"
    );

    @ExceptionHandler(ServiceException.class)
    public ResponseEntity<CommonResult<Void>> handleServiceException(ServiceException ex, HttpServletRequest request) {
        log.warn("[serviceException][uri={} code={} msg={}]",
                request.getRequestURI(), ex.getCode(), LogSanitizer.sanitize(ex.getMessage()));
        int code = ex.getCode() == null ? HttpStatus.OK.value() : ex.getCode();
        HttpStatus status = switch (code) {
            case 401, 100001, 100002, 100003, 100004, 100005 -> HttpStatus.UNAUTHORIZED;
            case 403 -> HttpStatus.FORBIDDEN;
            case 429 -> HttpStatus.TOO_MANY_REQUESTS;
            case 503 -> HttpStatus.SERVICE_UNAVAILABLE;
            default -> HttpStatus.OK;
        };
        return ResponseEntity.status(status).body(CommonResult.error(ex));
    }

    @ExceptionHandler(MultipartException.class)
    public CommonResult<Void> handleInvalidUpload(MultipartException ex, HttpServletRequest request) {
        String uri = request != null ? request.getRequestURI() : null;
        if (uri != null && COURSE_IMPORT_URI.matcher(uri).matches()) {
            if (isMaxUploadSizeExceeded(ex)) {
                return CommonResult.error(CourseErrorCodeConstants.COURSE_IMPORT_LIMIT_EXCEEDED);
            }
            return CommonResult.error(CourseErrorCodeConstants.COURSE_IMPORT_TEMPLATE_INVALID, "请检查上传格式，仅支持单个 .xlsx 文件");
        }
        if (uri != null && MATERIAL_URI.matcher(uri).matches()) {
            if (isMaxUploadSizeExceeded(ex)) {
                return CommonResult.error(MaterialErrorCodeConstants.MATERIAL_FILE_TOO_LARGE);
            }
            return CommonResult.error(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
        return CommonResult.error(GlobalErrorCodeConstants.BAD_REQUEST, "请检查上传格式，文件不能超过 2 MB");
    }

    private static boolean isMaxUploadSizeExceeded(Throwable ex) {
        Throwable cursor = ex;
        while (cursor != null) {
            if (cursor instanceof MaxUploadSizeExceededException) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public CommonResult<Void> handleNotReadable(HttpMessageNotReadableException ex) {
        return CommonResult.error(GlobalErrorCodeConstants.BAD_REQUEST, "请求体格式不正确");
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

    @ExceptionHandler({CannotCreateTransactionException.class, TransactionException.class, DataAccessException.class})
    public ResponseEntity<CommonResult<Void>> handleDatabaseUnavailable(Exception ex, HttpServletRequest request) {
        log.error("[databaseUnavailable][uri={} err={}]", request.getRequestURI(), ex.getClass().getSimpleName());
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(CommonResult.error(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "服务暂不可用，请稍后重试"));
    }

    @ExceptionHandler(Exception.class)
    public CommonResult<Void> handleUnexpectedException(Exception ex, HttpServletRequest request) {
        log.error("[unexpectedException][uri={} err={} msg={} at={}]",
                request.getRequestURI(),
                ex.getClass().getName(),
                LogSanitizer.sanitize(ex.getMessage()),
                LogSanitizer.firstAppFrame(ex));
        return CommonResult.error(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR);
    }
}
