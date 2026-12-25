package cn.learnloop.framework.handler;

import cn.learnloop.common.pojo.CommonResult;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.CannotCreateTransactionException;

import java.lang.reflect.Proxy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    private static HttpServletRequest stubRequest(String uri) {
        return (HttpServletRequest) Proxy.newProxyInstance(
                HttpServletRequest.class.getClassLoader(),
                new Class<?>[]{HttpServletRequest.class},
                (proxy, method, args) -> "getRequestURI".equals(method.getName()) ? uri : null
        );
    }

    @Test
    void returns503WhenTransactionCannotBeCreated() {
        HttpServletRequest request = stubRequest("/api/web/auth/logout");
        CannotCreateTransactionException ex = new CannotCreateTransactionException("db unreachable");

        ResponseEntity<CommonResult<Void>> response = handler.handleDatabaseUnavailable(ex, request);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(503, response.getBody().getCode());
        assertFalse(response.getBody().isSuccess());
    }

    @Test
    void returns503WhenDataAccessFails() {
        HttpServletRequest request = stubRequest("/api/web/auth/refresh");
        DataAccessResourceFailureException ex = new DataAccessResourceFailureException("connection refused");

        ResponseEntity<CommonResult<Void>> response = handler.handleDatabaseUnavailable(ex, request);

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, response.getStatusCode());
        assertNotNull(response.getBody());
        assertEquals(503, response.getBody().getCode());
    }

    @Test
    void returnsGeneric500WithoutStackTraceOrInternalDetails() {
        HttpServletRequest request = stubRequest("/api/web/auth/login");
        RuntimeException ex = new RuntimeException("password=SuperSecretValue123! SELECT * FROM sys_user");

        CommonResult<Void> result = handler.handleUnexpectedException(ex, request);

        assertEquals(500, result.getCode());
        assertFalse(result.isSuccess());
        assertNull(result.getData());
        assertFalse(result.getMsg().contains("SuperSecretValue123"));
        assertFalse(result.getMsg().contains("SELECT"));
        assertFalse(result.getMsg().contains("RuntimeException"));
    }

    @Test
    void sanitizesCredentialsTokensCookiesAndDigestsInLogs() {
        String digest = "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef";
        String bcrypt = "$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy";
        String raw = "login failed password=MySecretPass123! "
                + "{\"newPassword\":\"NewPass456!\"} "
                + "password_hash=\"" + bcrypt + "\" "
                + "access_token='snake-access-tok' "
                + "DB_PASSWORD=DbSecretValue99 "
                + "Authorization: Bearer opaque-secret-token-xyz "
                + "Cookie: ll_web_refresh=refresh-cookie-val; "
                + "X-Password-Change-Token: pwchg-tok-999 "
                + "hash=" + digest;

        String sanitized = LogSanitizer.sanitize(raw);

        assertFalse(sanitized.contains("MySecretPass123!"));
        assertFalse(sanitized.contains("NewPass456!"));
        assertFalse(sanitized.contains(bcrypt));
        assertFalse(sanitized.contains("snake-access-tok"));
        assertFalse(sanitized.contains("DbSecretValue99"));
        assertFalse(sanitized.contains("opaque-secret-token-xyz"));
        assertFalse(sanitized.contains("refresh-cookie-val"));
        assertFalse(sanitized.contains("pwchg-tok-999"));
        assertFalse(sanitized.contains(digest));
        assertTrue(sanitized.contains("[REDACTED]"));
        assertTrue(sanitized.contains("[REDACTED_DIGEST]"));
        assertTrue(LogSanitizer.sanitize(bcrypt).contains("[REDACTED_HASH]"));
    }

    @Test
    void extractsFirstLearnLoopFrameAndHandlesServiceException() {
        RuntimeException ex = new RuntimeException("bad password=\"SecretInServiceEx\"");
        String frame = LogSanitizer.firstAppFrame(ex);
        assertTrue(frame.startsWith("GlobalExceptionHandlerTest.extractsFirstLearnLoopFrameAndHandlesServiceException:"));

        HttpServletRequest request = stubRequest("/api/web/auth/login");
        ResponseEntity<CommonResult<Void>> resp = handler.handleServiceException(
                new cn.learnloop.common.exception.ServiceException(
                        cn.learnloop.common.exception.enums.GlobalErrorCodeConstants.BAD_REQUEST, "参数错误"),
                request
        );
        assertEquals(HttpStatus.OK, resp.getStatusCode());
        assertNotNull(resp.getBody());
        assertEquals(400, resp.getBody().getCode());
    }

    @Test
    void returnsCourseImportLimitErrorForCourseImportPathsAndKeepsM1TwoMbMessage() {
        var courseReq = stubRequest("/api/web/courses/101/members/import");
        var courseRes = handler.handleInvalidUpload(
                new org.springframework.web.multipart.MaxUploadSizeExceededException(6L * 1024 * 1024),
                courseReq
        );
        assertEquals(200801, courseRes.getCode());
        assertFalse(courseRes.isSuccess());

        var courseBadMultipart = handler.handleInvalidUpload(
                new org.springframework.web.multipart.MultipartException("malformed boundary"),
                courseReq
        );
        assertEquals(200802, courseBadMultipart.getCode());
        assertFalse(courseBadMultipart.isSuccess());

        var m1ImportReq = stubRequest("/api/web/system/users/import");
        var m1ImportRes = handler.handleInvalidUpload(
                new org.springframework.web.multipart.MaxUploadSizeExceededException(6L * 1024 * 1024),
                m1ImportReq
        );
        assertEquals(400, m1ImportRes.getCode());
        assertTrue(m1ImportRes.getMsg().contains("2 MB"));

        var avatarReq = stubRequest("/api/mobile/profile/avatar");
        var avatarRes = handler.handleInvalidUpload(
                new org.springframework.web.multipart.MaxUploadSizeExceededException(6L * 1024 * 1024),
                avatarReq
        );
        assertEquals(400, avatarRes.getCode());
        assertTrue(avatarRes.getMsg().contains("2 MB"));
    }
}
