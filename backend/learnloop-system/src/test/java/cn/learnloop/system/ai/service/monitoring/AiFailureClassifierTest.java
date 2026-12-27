package cn.learnloop.system.ai.service.monitoring;

import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.service.model.AiCallCancelledException;
import cn.learnloop.system.ai.service.model.AiCredentialUnavailableException;
import cn.learnloop.system.ai.service.model.AiOutboundBlockedException;
import cn.learnloop.system.ai.service.model.AiRedirectBlockedException;
import com.openai.errors.OpenAIInvalidDataException;
import com.openai.errors.OpenAIServiceException;
import com.openai.errors.SseException;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.concurrent.CancellationException;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiFailureClassifierTest {

    @Test
    void mapsCustomAndTransportExceptionsWithoutReadingMessage() {
        assertEquals(AiFailureCategory.REDIRECT_BLOCKED, AiFailureClassifier.classify(new AiRedirectBlockedException()));
        assertEquals(AiFailureCategory.OUTBOUND_BLOCKED, AiFailureClassifier.classify(new AiOutboundBlockedException()));
        assertEquals(AiFailureCategory.CANCELLED, AiFailureClassifier.classify(new AiCallCancelledException()));
        assertEquals(AiFailureCategory.CANCELLED, AiFailureClassifier.classify(new CancellationException()));
        assertEquals(AiFailureCategory.DIMENSION_MISMATCH,
                AiFailureClassifier.classify(new AiDimensionMismatchException()));
        assertEquals(AiFailureCategory.MALFORMED_RESPONSE,
                AiFailureClassifier.classify(new AiMalformedResponseException()));
        assertEquals(AiFailureCategory.CREDENTIAL_UNAVAILABLE,
                AiFailureClassifier.classify(new AiCredentialUnavailableException()));
        assertEquals(AiFailureCategory.TIMEOUT, AiFailureClassifier.classify(new SocketTimeoutException("secret")));
        assertEquals(AiFailureCategory.TIMEOUT, AiFailureClassifier.classify(new TimeoutException("secret")));
        assertEquals(AiFailureCategory.CONNECTION, AiFailureClassifier.classify(new IOException("secret-body")));
        assertEquals(AiFailureCategory.UNKNOWN, AiFailureClassifier.classify(new IllegalStateException("secret")));
        assertEquals(AiFailureCategory.UNKNOWN, AiFailureClassifier.classify(null));
    }

    @Test
    void walksCauseChainAndPrefersSpecificCategoriesOverIoFallback() {
        RuntimeException wrapped = new RuntimeException("outer", new SocketTimeoutException("inner"));
        assertEquals(AiFailureCategory.TIMEOUT, AiFailureClassifier.classify(wrapped));

        RuntimeException wrappedConnect = new RuntimeException("outer", new IOException("inner"));
        assertEquals(AiFailureCategory.CONNECTION, AiFailureClassifier.classify(wrappedConnect));

        RuntimeException wrappedBlocked = new RuntimeException("outer", new AiOutboundBlockedException());
        assertEquals(AiFailureCategory.OUTBOUND_BLOCKED, AiFailureClassifier.classify(wrappedBlocked));
    }

    @Test
    void mapsOpenAiServiceStatusCodes() {
        assertEquals(AiFailureCategory.AUTHENTICATION, AiFailureClassifier.classify(serviceError(401)));
        assertEquals(AiFailureCategory.AUTHENTICATION, AiFailureClassifier.classify(serviceError(403)));
        assertEquals(AiFailureCategory.RATE_LIMITED, AiFailureClassifier.classify(serviceError(429)));
        assertEquals(AiFailureCategory.TIMEOUT, AiFailureClassifier.classify(serviceError(408)));
        assertEquals(AiFailureCategory.INVALID_REQUEST, AiFailureClassifier.classify(serviceError(400)));
        assertEquals(AiFailureCategory.INVALID_REQUEST, AiFailureClassifier.classify(serviceError(404)));
        assertEquals(AiFailureCategory.SERVER_ERROR, AiFailureClassifier.classify(serviceError(500)));
        assertEquals(AiFailureCategory.SERVER_ERROR, AiFailureClassifier.classify(serviceError(503)));
        assertEquals(AiFailureCategory.UNKNOWN, AiFailureClassifier.classify(serviceError(302)));
    }

    @Test
    void mapsInvalidProviderPayloadsToMalformedResponse() {
        assertEquals(AiFailureCategory.MALFORMED_RESPONSE,
                AiFailureClassifier.classify(mock(OpenAIInvalidDataException.class)));
        assertEquals(AiFailureCategory.MALFORMED_RESPONSE,
                AiFailureClassifier.classify(mock(SseException.class)));
    }

    private static OpenAIServiceException serviceError(int statusCode) {
        OpenAIServiceException exception = mock(OpenAIServiceException.class);
        when(exception.statusCode()).thenReturn(statusCode);
        return exception;
    }
}
