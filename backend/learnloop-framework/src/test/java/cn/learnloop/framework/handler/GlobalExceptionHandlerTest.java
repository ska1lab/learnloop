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
}
