package cn.learnloop.web;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.AuthProperties;
import cn.learnloop.web.controller.common.CookieRequestGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * {@link CookieRequestGuard} 严格 {@code Origin} 与请求头校验单元测试（无外部依赖）。
 */
class CookieRequestGuardTest {

    private AuthProperties authProperties;
    private AuditLogService auditLogService;
    private CookieRequestGuard guard;

    @BeforeEach
    void setUp() {
        authProperties = new AuthProperties();
        authProperties.setTrustedOrigins(List.of(
                "http://localhost:5173",
                "http://127.0.0.1:5173",
                "http://localhost:9000",
                "http://127.0.0.1:9000"
        ));
        auditLogService = mock(AuditLogService.class);
        guard = new CookieRequestGuard(authProperties, auditLogService);
    }

    @Test
    void allowsTrustedWebAndMobileOriginsWithValidHeader() {
        MockHttpServletRequest webReq = new MockHttpServletRequest("POST", "/api/web/auth/refresh");
        webReq.addHeader(CookieRequestGuard.REQUEST_HEADER, "1");
        webReq.addHeader("Origin", "http://localhost:5173");
        assertDoesNotThrow(() -> guard.verify(webReq, ClientType.WEB, "127.0.0.1"));

        MockHttpServletRequest mobileReq = new MockHttpServletRequest("POST", "/api/mobile/auth/refresh");
        mobileReq.addHeader(CookieRequestGuard.REQUEST_HEADER, "1");
        mobileReq.addHeader("Origin", "HTTP://localhost:9000");
        assertDoesNotThrow(() -> guard.verify(mobileReq, ClientType.MOBILE, "127.0.0.1"));

        verifyNoInteractions(auditLogService);
    }

    @Test
    void rejectsMissingOrigin() {
        MockHttpServletRequest req = baseRequest("/api/web/auth/refresh");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.verify(req, ClientType.WEB, "127.0.0.1"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verifyDenied("Web", "/api/web/auth/refresh", "UNTRUSTED_ORIGIN", "");
    }

    @Test
    void rejectsBlankOrigin() {
        MockHttpServletRequest req = baseRequest("/api/web/auth/refresh");
        req.addHeader("Origin", "   ");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.verify(req, ClientType.WEB, "127.0.0.1"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verifyDenied("Web", "/api/web/auth/refresh", "UNTRUSTED_ORIGIN", "   ");
    }

    @Test
    void rejectsNullLiteralOrigin() {
        MockHttpServletRequest req = baseRequest("/api/web/auth/refresh");
        req.addHeader("Origin", "null");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.verify(req, ClientType.WEB, "127.0.0.1"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verifyDenied("Web", "/api/web/auth/refresh", "UNTRUSTED_ORIGIN", "null");
    }

    @Test
    void rejectsMissingOriginEvenWithTrustedReferer() {
        MockHttpServletRequest req = baseRequest("/api/web/auth/refresh");
        req.addHeader("Referer", "http://localhost:5173/login");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.verify(req, ClientType.WEB, "127.0.0.1"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verifyDenied("Web", "/api/web/auth/refresh", "UNTRUSTED_ORIGIN", "");
    }

    @Test
    void rejectsUntrustedOrigin() {
        MockHttpServletRequest req = baseRequest("/api/web/auth/refresh");
        req.addHeader("Origin", "https://evil.example.com");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.verify(req, ClientType.WEB, "127.0.0.1"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verifyDenied("Web", "/api/web/auth/refresh", "UNTRUSTED_ORIGIN", "https://evil.example.com");
    }

    @Test
    void rejectsMissingRequestHeader() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/web/auth/refresh");
        req.addHeader("Origin", "http://localhost:5173");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.verify(req, ClientType.WEB, "127.0.0.1"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verifyDenied("Web", "/api/web/auth/refresh", "MISSING_REQUEST_HEADER", "");
    }

    @Test
    void rejectsWrongRequestHeaderValue() {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", "/api/web/auth/refresh");
        req.addHeader(CookieRequestGuard.REQUEST_HEADER, "0");
        req.addHeader("Origin", "http://localhost:5173");

        ServiceException ex = assertThrows(ServiceException.class,
                () -> guard.verify(req, ClientType.WEB, "127.0.0.1"));
        assertEquals(GlobalErrorCodeConstants.FORBIDDEN.code(), ex.getCode());
        verifyDenied("Web", "/api/web/auth/refresh", "MISSING_REQUEST_HEADER", "");
    }

    private MockHttpServletRequest baseRequest(String path) {
        MockHttpServletRequest req = new MockHttpServletRequest("POST", path);
        req.addHeader(CookieRequestGuard.REQUEST_HEADER, "1");
        return req;
    }

    private void verifyDenied(String clientType, String path, String reason, String origin) {
        verify(auditLogService).recordIndependent(
                eq(AuditEventType.ACCESS_DENIED),
                isNull(),
                isNull(),
                isNull(),
                eq(clientType),
                eq("127.0.0.1"),
                eq(false),
                eq(reason),
                eq(Map.of("path", path, "reason", reason, "origin", origin))
        );
    }
}
