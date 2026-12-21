package cn.learnloop.framework.security.core.handler;

import cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.common.pojo.CommonResult;
import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Spring Security 方法级异常处理器：将 @PreAuthorize 拒绝访问统一转为 HTTP 403 CommonResult。
 */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class SecurityExceptionHandler {

    @ExceptionHandler(AccessDeniedException.class)
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public CommonResult<Void> handleAccessDenied(AccessDeniedException ex, HttpServletRequest request) {
        log.warn("[accessDenied][uri={}]", request.getRequestURI());
        return CommonResult.error(GlobalErrorCodeConstants.FORBIDDEN);
    }
}
