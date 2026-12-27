package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.config.AiProperties;
import cn.learnloop.system.ai.domain.entity.AiInvocationLog;
import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.mapper.AiModelConfigVersionMapper;
import cn.learnloop.system.ai.mapper.AiRuntimeControlMapper;
import cn.learnloop.system.ai.service.monitoring.AiInvocationRecorder;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class AiConnectivityTesterLocalHttpTest {

    private static final String MASTER_KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));

    private HttpServer server;
    private int port;
    private AiCredentialCipher cipher;
    private AiInvocationRecorder recorder;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.setExecutor(java.util.concurrent.Executors.newCachedThreadPool());
        server.start();
        cipher = new AiCredentialCipher("v1:" + MASTER_KEY, "v1");
        recorder = mock(AiInvocationRecorder.class);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    private AiConnectivityTester tester(boolean allowLocal, List<String> approvedTargets) {
        AiProperties properties = new AiProperties();
        AiOutboundPolicy policy = new AiOutboundPolicy(approvedTargets, allowLocal);
        AiModelClientFactory factory = new AiModelClientFactory(cipher, policy);
        DynamicAiModelRegistry registry = new DynamicAiModelRegistry(
                mock(AiRuntimeControlMapper.class),
                mock(AiModelConfigVersionMapper.class),
                factory,
                properties
        );
        AiCallExecutor executor = new AiCallExecutor(recorder);
        return new AiConnectivityTester(registry, executor);
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + port + "/v1";
    }

    private AiModelConfigVersion chatVersion(boolean streamEnabled, boolean credential) {
        AiModelConfigVersion version = new AiModelConfigVersion();
        version.setId(11L);
        version.setConfigId(5L);
        version.setModelType("CHAT");
        version.setVersionNo(1);
        version.setStatus("DRAFT");
        version.setProvider("OPENAI_COMPATIBLE");
        version.setBaseUrl(baseUrl());
        version.setModelName("probe-chat");
        version.setTimeoutMs(5000);
        version.setMaxRetries(1);
        version.setTemperature(0.2);
        version.setMaxOutputTokens(128);
        version.setContextWindow(8192);
        version.setStreamEnabled(streamEnabled);
        version.setReasoningCompat("NONE");
        version.setCredentialPresent(credential);
        if (credential) {
            EncryptedCredential encrypted = cipher.encrypt("CHAT", 5L, 1, "sk-chat-secret-12345678");
            version.setCredentialCiphertext(encrypted.ciphertext());
            version.setCredentialNonce(encrypted.nonce());
            version.setCredentialKeyVersion(encrypted.keyVersion());
            version.setCredentialMask(encrypted.mask());
        }
        return version;
    }

    private AiModelConfigVersion embeddingVersion(int dimensions, boolean credential) {
        AiModelConfigVersion version = new AiModelConfigVersion();
        version.setId(12L);
        version.setConfigId(6L);
        version.setModelType("EMBEDDING");
        version.setVersionNo(1);
        version.setStatus("DRAFT");
        version.setProvider("OPENAI_COMPATIBLE");
        version.setBaseUrl(baseUrl());
        version.setModelName("probe-embed");
        version.setTimeoutMs(5000);
        version.setMaxRetries(1);
        version.setDimensions(dimensions);
        version.setMaxInputLength(2048);
        version.setMaxBatchSize(16);
        version.setOutputDimensionsEnabled(false);
        version.setInputProcessingVersion("v1");
        version.setCredentialPresent(credential);
        if (credential) {
            EncryptedCredential encrypted = cipher.encrypt("EMBEDDING", 6L, 1, "sk-embed-secret-87654321");
            version.setCredentialCiphertext(encrypted.ciphertext());
            version.setCredentialNonce(encrypted.nonce());
            version.setCredentialKeyVersion(encrypted.keyVersion());
            version.setCredentialMask(encrypted.mask());
        }
        return version;
    }

    private void respond(HttpExchange exchange, int status, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }

    @Test
    void keylessLocalChatProbeSucceedsAndRecordsInvocation() throws Exception {
        AtomicReference<String> authHeader = new AtomicReference<>();
        AtomicReference<String> requestBody = new AtomicReference<>();
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/v1/chat/completions", exchange -> {
            hits.incrementAndGet();
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            requestBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            assertNotNull(exchange.getRequestBody());
            respond(exchange, 200, """
                    {"id":"chatcmpl-1","object":"chat.completion","created":123,
                     "model":"probe-chat-2026",
                     "choices":[{"index":0,"message":{"role":"assistant","content":"pong"},"finish_reason":"stop"}],
                     "usage":{"prompt_tokens":5,"completion_tokens":2,"total_tokens":7}}
                    """);
        });
        AiConnectivityTester tester = tester(true, List.of(baseUrl()));
        AiConnectivityTester.ProbeResult result = tester.probe(chatVersion(false, false));

        assertTrue(result.success(), "probe should succeed: " + result.failureCategory());
        assertNull(result.failureCategory());
        assertEquals("probe-chat-2026", result.observedModel());
        assertEquals(0, result.retryCount());
        assertEquals(200, result.httpStatus());
        assertNotNull(result.traceId());
        assertEquals(1, hits.get());
        assertNull(authHeader.get(), "keyless request must not carry Authorization");
        assertTrue(requestBody.get().contains("LearnLoop connectivity probe"));
        assertTrue(requestBody.get().contains("probe-chat"));

        ArgumentCaptor<AiInvocationLog> captor = ArgumentCaptor.forClass(AiInvocationLog.class);
        verify(recorder).record(captor.capture());
        AiInvocationLog log = captor.getValue();
        assertEquals("ADMIN_CONNECTIVITY_TEST", log.getPurpose());
        assertEquals("CHAT", log.getModelType());
        assertEquals(5L, log.getConfigId());
        assertEquals(11L, log.getConfigVersionId());
        assertEquals(result.traceId(), log.getTraceId());
        assertTrue(log.getSuccess());
        assertNull(log.getFailureCategory());
        assertEquals(0, log.getRetryCount());
        assertEquals(200, log.getHttpStatus());
        assertEquals(5, log.getInputTokens());
        assertEquals(2, log.getOutputTokens());
        assertEquals(7, log.getTotalTokens());
        assertEquals("connectivity-probe", log.getTaskRef());
        assertNull(log.getTurnRef());
    }

    @Test
    void embeddingProbeSendsBearerKeyAndVerifiesDimensions() throws Exception {
        AtomicReference<String> authHeader = new AtomicReference<>();
        server.createContext("/v1/embeddings", exchange -> {
            authHeader.set(exchange.getRequestHeaders().getFirst("Authorization"));
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 200, """
                    {"object":"list","data":[{"object":"embedding","index":0,"embedding":[0.1,0.2]}],
                     "model":"probe-embed-2026","usage":{"prompt_tokens":3,"total_tokens":3}}
                    """);
        });
        AiConnectivityTester tester = tester(true, List.of(baseUrl()));
        AiConnectivityTester.ProbeResult result = tester.probe(embeddingVersion(2, true));

        assertTrue(result.success(), "embedding probe should succeed: " + result.failureCategory());
        assertEquals(2, result.observedDimensions());
        assertEquals("probe-embed-2026", result.observedModel());
        assertEquals("Bearer sk-embed-secret-87654321", authHeader.get());

        ArgumentCaptor<AiInvocationLog> captor = ArgumentCaptor.forClass(AiInvocationLog.class);
        verify(recorder).record(captor.capture());
        AiInvocationLog log = captor.getValue();
        assertEquals("EMBEDDING", log.getModelType());
        assertEquals(6L, log.getConfigId());
        assertEquals(12L, log.getConfigVersionId());
        assertTrue(log.getSuccess());
        assertEquals(3, log.getInputTokens());
    }

    @Test
    void dimensionMismatchFailsWithoutRetry() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/v1/embeddings", exchange -> {
            hits.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 200, """
                    {"object":"list","data":[{"object":"embedding","index":0,"embedding":[0.1,0.2,0.3]}],
                     "model":"probe-embed-2026","usage":{"prompt_tokens":3,"total_tokens":3}}
                    """);
        });
        AiConnectivityTester tester = tester(true, List.of(baseUrl()));
        AiConnectivityTester.ProbeResult result = tester.probe(embeddingVersion(2, true));

        assertFalse(result.success());
        assertEquals(AiFailureCategory.DIMENSION_MISMATCH, result.failureCategory());
        assertEquals(1, hits.get());
        assertEquals(0, result.retryCount());
    }

    @Test
    void rateLimitedProbeDoesNotRetryBecauseProbeForcesZeroRetries() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/v1/chat/completions", exchange -> {
            hits.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("Retry-After", "1");
            respond(exchange, 429, "{\"error\":{\"message\":\"secret-provider-detail\",\"type\":\"rate_limit\"}}");
        });
        AiConnectivityTester tester = tester(true, List.of(baseUrl()));
        AiConnectivityTester.ProbeResult result = tester.probe(chatVersion(false, false));

        assertFalse(result.success());
        assertEquals(AiFailureCategory.RATE_LIMITED, result.failureCategory());
        assertEquals(1, hits.get());
        assertEquals(0, result.retryCount());
        assertEquals(429, result.httpStatus());

        ArgumentCaptor<AiInvocationLog> captor = ArgumentCaptor.forClass(AiInvocationLog.class);
        verify(recorder).record(captor.capture());
        assertFalse(captor.getValue().getSuccess());
        assertEquals("RATE_LIMITED", captor.getValue().getFailureCategory());
        assertEquals(429, captor.getValue().getHttpStatus());
    }

    @Test
    void redirectIsBlockedAndNeverFollowed() throws Exception {
        AtomicInteger redirectHits = new AtomicInteger();
        AtomicInteger secondHits = new AtomicInteger();
        server.createContext("/v1/chat/completions", exchange -> {
            redirectHits.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            exchange.getResponseHeaders().add("Location", "http://127.0.0.1:" + port + "/v1/other");
            respond(exchange, 302, "");
        });
        server.createContext("/v1/other", exchange -> {
            secondHits.incrementAndGet();
            exchange.getRequestBody().readAllBytes();
            respond(exchange, 200, "{}");
        });
        AiConnectivityTester tester = tester(true, List.of(baseUrl()));
        AiConnectivityTester.ProbeResult result = tester.probe(chatVersion(false, false));

        assertFalse(result.success());
        assertEquals(AiFailureCategory.REDIRECT_BLOCKED, result.failureCategory());
        assertEquals(1, redirectHits.get());
        assertEquals(0, secondHits.get());
    }

    @Test
    void unapprovedTargetMakesZeroRequests() {
        AiConnectivityTester tester = tester(true, List.of("http://127.0.0.1:" + (port + 1) + "/v1"));
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/v1/chat/completions", exchange -> {
            hits.incrementAndGet();
            respond(exchange, 200, "{}");
        });
        AiConnectivityTester.ProbeResult result = tester.probe(chatVersion(false, false));

        assertFalse(result.success());
        assertEquals(AiFailureCategory.OUTBOUND_BLOCKED, result.failureCategory());
        assertEquals(0, hits.get());
        assertEquals(0, result.retryCount());
    }
}
