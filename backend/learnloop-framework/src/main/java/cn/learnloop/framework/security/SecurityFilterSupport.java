package cn.learnloop.framework.security;

import cn.learnloop.common.pojo.CommonResult;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * 安全过滤器公共工具：路径标准化与统一 {@link CommonResult} JSON 错误响应写入。
 */
final class SecurityFilterSupport {

    private SecurityFilterSupport() {
    }

    static String resolveRequestPath(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null || uri.isEmpty()) {
            return "";
        }
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }

    static void writeNoStoreErrorJson(HttpServletResponse response,
                                      int httpStatus,
                                      CommonResult<Void> result) throws IOException {
        response.setStatus(httpStatus);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
        String escapedMsg = result.getMsg() == null
                ? ""
                : result.getMsg().replace("\\", "\\\\").replace("\"", "\\\"");
        response.getWriter().write(String.format(
                "{\"code\":%d,\"data\":null,\"msg\":\"%s\",\"success\":false}",
                result.getCode(),
                escapedMsg
        ));
    }
}
