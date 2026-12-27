package cn.learnloop.system.ai.service.monitoring;

import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.service.model.AiCallCancelledException;
import cn.learnloop.system.ai.service.model.AiCredentialUnavailableException;
import cn.learnloop.system.ai.service.model.AiOutboundBlockedException;
import cn.learnloop.system.ai.service.model.AiRedirectBlockedException;
import com.openai.errors.OpenAIInvalidDataException;
import com.openai.errors.OpenAIServiceException;
import com.openai.errors.SseException;
import tools.jackson.core.JacksonException;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;

/**
 * 将底层异常/HTTP 状态映射为有限脱敏分类；绝不读取或透传异常 message 或供应商响应体。
 */
public final class AiFailureClassifier {

    private AiFailureClassifier() {
    }

    public static AiFailureCategory classify(Throwable throwable) {
        Throwable current = throwable;
        AiFailureCategory fallback = AiFailureCategory.UNKNOWN;
        int depth = 0;
        while (current != null && depth < 20) {
            if (current instanceof AiRedirectBlockedException) {
                return AiFailureCategory.REDIRECT_BLOCKED;
            }
            if (current instanceof AiOutboundBlockedException) {
                return AiFailureCategory.OUTBOUND_BLOCKED;
            }
            if (current instanceof AiCallCancelledException || current instanceof CancellationException) {
                return AiFailureCategory.CANCELLED;
            }
            if (current instanceof AiDimensionMismatchException) {
                return AiFailureCategory.DIMENSION_MISMATCH;
            }
            if (current instanceof AiMalformedResponseException) {
                return AiFailureCategory.MALFORMED_RESPONSE;
            }
            if (current instanceof AiCredentialUnavailableException) {
                return AiFailureCategory.CREDENTIAL_UNAVAILABLE;
            }
            if (current instanceof OpenAIInvalidDataException || current instanceof SseException
                    || current instanceof JacksonException) {
                return AiFailureCategory.MALFORMED_RESPONSE;
            }
            if (current instanceof OpenAIServiceException serviceException) {
                return classifyStatus(serviceException.statusCode());
            }
            if (current instanceof SocketTimeoutException || current instanceof TimeoutException
                    || current instanceof InterruptedIOException) {
                return AiFailureCategory.TIMEOUT;
            }
            if (isJacksonException(current)) {
                return AiFailureCategory.MALFORMED_RESPONSE;
            }
            if (current instanceof IOException) {
                fallback = AiFailureCategory.CONNECTION;
            }
            current = current.getCause();
            depth++;
        }
        return fallback;
    }

    private static AiFailureCategory classifyStatus(int statusCode) {
        if (statusCode == 401 || statusCode == 403) {
            return AiFailureCategory.AUTHENTICATION;
        }
        if (statusCode == 429) {
            return AiFailureCategory.RATE_LIMITED;
        }
        if (statusCode == 408) {
            return AiFailureCategory.TIMEOUT;
        }
        if (statusCode >= 400 && statusCode < 500) {
            return AiFailureCategory.INVALID_REQUEST;
        }
        if (statusCode >= 500 && statusCode < 600) {
            return AiFailureCategory.SERVER_ERROR;
        }
        return AiFailureCategory.UNKNOWN;
    }

    private static boolean isJacksonException(Throwable throwable) {
        String name = throwable.getClass().getName();
        return name.startsWith("com.fasterxml.jackson.core.JsonProcessingException")
                || name.startsWith("tools.jackson.core.JacksonException");
    }
}
