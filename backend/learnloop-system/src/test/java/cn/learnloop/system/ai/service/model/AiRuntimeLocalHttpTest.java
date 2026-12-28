package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.config.AiProperties;
import cn.learnloop.system.ai.domain.entity.AiInvocationLog;
import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.entity.AiRuntimeControl;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.mapper.AiModelConfigVersionMapper;
import cn.learnloop.system.ai.mapper.AiRuntimeControlMapper;
import cn.learnloop.system.ai.service.monitoring.AiInvocationRecorder;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 受控本地 HTTP 替身下的统一调用封装验证：重试、认证失败不重试、超时、流式、热切换、密钥轮换、紧急停用取消、脱敏与调用明细尽力写入。
 */
class AiRuntimeLocalHttpTest {

    private static final String MASTER_KEY = Base64.getEncoder()
            .encodeToString("0123456789abcdef0123456789abcdef".getBytes(StandardCharsets.UTF_8));
    private static final String OLD_KEY = "sk-local-old-key-00000001";
    private static final String NEW_KEY = "sk-local-new-key-00000002";

    private HttpServer server;
    private int port;
    private AiCredentialCipher cipher;
    private AiInvocationRecorder recorder;
    private AiRuntimeControlMapper controlMapper;
    private AiModelConfigVersionMapper versionMapper;
    private AiProperties properties;
    private AtomicReference<AiModelConfigVersion> activeChat;
    private DynamicAiModelRegistry registry;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        port = server.getAddress().getPort();
        server.setExecutor(Executors.newCachedThreadPool());
        server.start();
        cipher = new AiCredentialCipher("v1:" + MASTER_KEY, "v1");
        recorder = mock(AiInvocationRecorder.class);
        controlMapper = mock(AiRuntimeControlMapper.class);
        versionMapper = mock(AiModelConfigVersionMapper.class);
        AiRuntimeControl control = new AiRuntimeControl();
        control.setId(1L);
        control.setGlobalDisabled(false);
        control.setVersion(1);
        when(controlMapper.selectControl()).thenReturn(control);
        activeChat = new AtomicReference<>();
        when(versionMapper.selectActiveByModelType(anyString())).thenAnswer(inv -> {
            Object type = inv.getArgument(0);
            if ("CHAT".equals(type)) {
                return activeChat.get();
            }
            return null;
        });
        properties = new AiProperties();
        AiOutboundPolicy policy = new AiOutboundPolicy(List.of(baseUrl()), true);
        AiModelClientFactory factory = new AiModelClientFactory(cipher, policy);
        registry = new DynamicAiModelRegistry(controlMapper, versionMapper, factory, properties);
    }

    @AfterEach
    void tearDown() {
        if (registry != null) {
            registry.shutdown();
        }
        if (server != null) {
            server.stop(0);
        }
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + port + "/v1";
    }

    private AiModelConfigVersion chatVersion(long versionId, int versionNo, String modelName,
                                             String apiKey, int maxRetries, int timeoutMs, boolean stream) {
        AiModelConfigVersion version = new AiModelConfigVersion();
        version.setId(versionId);
        version.setConfigId(5L);
        version.setModelType("CHAT");
        version.setVersionNo(versionNo);
        version.setStatus("ACTIVE");
        version.setProvider("OPENAI_COMPATIBLE");
        version.setBaseUrl(baseUrl());
        version.setModelName(modelName);
        version.setTimeoutMs(timeoutMs);
        version.setMaxRetries(maxRetries);
        version.setTemperature(0.2);
        version.setMaxOutputTokens(128);
        version.setContextWindow(8192);
        version.setStreamEnabled(stream);
        version.setReasoningCompat("NONE");
        version.setCredentialPresent(apiKey != null);
        if (apiKey != null) {
            EncryptedCredential encrypted = cipher.encrypt("CHAT", 5L, versionNo, apiKey);
            version.setCredentialCiphertext(encrypted.ciphertext());
            version.setCredentialNonce(encrypted.nonce());
            version.setCredentialKeyVersion(encrypted.keyVersion());
            version.setCredentialMask(encrypted.mask());
        }
        return version;
    }

    private static AiCallOutput<String> callChat(ModelLease lease, String text) {
        ChatResponse response = lease.chatModel().call(new Prompt(text));
        String out = response.getResult() != null && response.getResult().getOutput() != null
                ? response.getResult().getOutput().getText() : null;
        Usage usage = response.getMetadata() != null ? response.getMetadata().getUsage() : null;
        Integer input = usage == null ? null : usage.getPromptTokens();
        Integer output = usage == null ? null : usage.getCompletionTokens();
        Integer total = usage == null ? null : usage.getTotalTokens();
        return new AiCallOutput<>(out, input, output, total);
    }

    private static void respond(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(status, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    private static void readBody(HttpExchange exchange) throws IOException {
        exchange.getRequestBody().readAllBytes();
    }

    private static String chatSuccess(String model, String content) {
        return """
                {"id":"chatcmpl-local","object":"chat.completion","created":123,
                 "model":"%s",
                 "choices":[{"index":0,"message":{"role":"assistant","content":"%s"},"finish_reason":"stop"}],
                 "usage":{"prompt_tokens":4,"completion_tokens":2,"total_tokens":6}}
                """.formatted(model, content);
    }

    private AiCallResult<String> callActive(AiModelType type, AiCallPurpose purpose, String text) {
        return new AiCallExecutor(recorder).execute(type, purpose, "t1", null,
                () -> registry.acquire(type), lease -> callChat(lease, text));
    }

    @Test
    void retriesRateLimitOnceThenSucceedsAndRecordsRetryCount() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/v1/chat/completions", exchange -> {
            int n = hits.incrementAndGet();
            readBody(exchange);
            if (n == 1) {
                exchange.getResponseHeaders().add("Retry-After", "0");
                respond(exchange, 429, "application/json", "{\"error\":{\"message\":\"busy\"}}");
            } else {
                respond(exchange, 200, "application/json", chatSuccess("local-chat", "ok"));
            }
        });
        activeChat.set(chatVersion(101L, 1, "local-chat", OLD_KEY, 1, 5000, false));

        AiCallResult<String> result = callActive(AiModelType.CHAT, AiCallPurpose.ANSWER_GENERATION, "hello");

        assertTrue(result.success(), "expected success after retry, got " + result.failureCategory());
        assertEquals("ok", result.value());
        assertEquals(1, result.retryCount());
        assertEquals(200, result.httpStatus());
        assertEquals(2, hits.get());
        assertEquals(4, result.inputTokens());
        assertEquals(2, result.outputTokens());
        assertEquals(6, result.totalTokens());

        ArgumentCaptor<AiInvocationLog> captor = ArgumentCaptor.forClass(AiInvocationLog.class);
        verify(recorder).record(captor.capture());
        AiInvocationLog log = captor.getValue();
        assertEquals("ANSWER_GENERATION", log.getPurpose());
        assertEquals(1, log.getRetryCount());
        assertEquals(200, log.getHttpStatus());
        assertTrue(log.getSuccess());
        assertEquals(5L, log.getConfigId());
        assertEquals(101L, log.getConfigVersionId());
        assertEquals("t1", log.getTaskRef());
    }

    @Test
    void authenticationFailureDoesNotRetryEvenWhenRetriesConfigured() throws Exception {
        AtomicInteger hits = new AtomicInteger();
        server.createContext("/v1/chat/completions", exchange -> {
            hits.incrementAndGet();
            readBody(exchange);
            respond(exchange, 401, "application/json",
                    "{\"error\":{\"message\":\"provider-secret-detail\",\"type\":\"invalid_request_error\"}}");
        });
        activeChat.set(chatVersion(101L, 1, "local-chat", OLD_KEY, 2, 5000, false));

        AiCallResult<String> result = callActive(AiModelType.CHAT, AiCallPurpose.ANSWER_GENERATION, "hello");

        assertFalse(result.success());
        assertEquals(AiFailureCategory.AUTHENTICATION, result.failureCategory());
        assertEquals(0, result.retryCount());
        assertEquals(401, result.httpStatus());
        assertEquals(1, hits.get());
        assertFalse(String.valueOf(result).contains("provider-secret-detail"));

        ArgumentCaptor<AiInvocationLog> captor = ArgumentCaptor.forClass(AiInvocationLog.class);
        verify(recorder).record(captor.capture());
        AiInvocationLog log = captor.getValue();
        assertFalse(log.getSuccess());
        assertEquals("AUTHENTICATION", log.getFailureCategory());
        assertNull(log.getInputTokens());
        assertEquals(401, log.getHttpStatus());
    }

    @Test
    void connectionFailureIsClassifiedAndRecorded() throws Exception {
        int closedPort;
        try (ServerSocket socket = new ServerSocket(0)) {
            closedPort = socket.getLocalPort();
        }
        String unreachableBase = "http://127.0.0.1:" + closedPort + "/v1";
        AiOutboundPolicy policy = new AiOutboundPolicy(List.of(unreachableBase), true);
        AiModelClientFactory factory = new AiModelClientFactory(cipher, policy);
        registry.shutdown();
        registry = new DynamicAiModelRegistry(controlMapper, versionMapper, factory, properties);
        AiModelConfigVersion version = chatVersion(101L, 1, "local-chat", OLD_KEY, 0, 5000, false);
        version.setBaseUrl(unreachableBase);
        activeChat.set(version);

        AiCallResult<String> result = callActive(AiModelType.CHAT, AiCallPurpose.ANSWER_GENERATION, "hello");

        assertFalse(result.success());
        assertEquals(AiFailureCategory.CONNECTION, result.failureCategory());
        assertNull(result.httpStatus());
        ArgumentCaptor<AiInvocationLog> captor = ArgumentCaptor.forClass(AiInvocationLog.class);
        verify(recorder).record(captor.capture());
        assertEquals("CONNECTION", captor.getValue().getFailureCategory());
        assertNull(captor.getValue().getHttpStatus());
    }

    @Test
    void requestTimeoutFailsAsTimeoutWithoutRetry() throws Exception {
        server.createContext("/v1/chat/completions", exchange -> {
            readBody(exchange);
            try {
                Thread.sleep(1200);
                respond(exchange, 200, "application/json", chatSuccess("local-chat", "late"));
            } catch (IOException | InterruptedException ignored) {
                // client already timed out
            }
        });
        activeChat.set(chatVersion(101L, 1, "local-chat", OLD_KEY, 0, 250, false));

        AiCallResult<String> result = callActive(AiModelType.CHAT, AiCallPurpose.ANSWER_GENERATION, "hello");

        assertFalse(result.success());
        assertEquals(AiFailureCategory.TIMEOUT, result.failureCategory());
        assertEquals(0, result.retryCount());
        assertTrue(result.durationMs() < 1100, "timeout should abort well before server response");
        ArgumentCaptor<AiInvocationLog> captor = ArgumentCaptor.forClass(AiInvocationLog.class);
        verify(recorder).record(captor.capture());
        assertEquals("TIMEOUT", captor.getValue().getFailureCategory());
    }

    @Test
    void streamingChatProbeSucceedsOverSse() throws Exception {
        server.createContext("/v1/chat/completions", exchange -> {
            readBody(exchange);
            String sse = """
                    data: {"id":"chatcmpl-stream","object":"chat.completion.chunk","created":123,"model":"local-stream-model","choices":[{"index":0,"delta":{"role":"assistant","content":"pong"},"finish_reason":null}]}

                    data: {"id":"chatcmpl-stream","object":"chat.completion.chunk","created":123,"model":"local-stream-model","choices":[{"index":0,"delta":{},"finish_reason":"stop"}],"usage":{"prompt_tokens":3,"completion_tokens":1,"total_tokens":4}}

                    data: [DONE]

                    """;
            respond(exchange, 200, "text/event-stream", sse);
        });
        activeChat.set(chatVersion(101L, 1, "local-stream-model", OLD_KEY, 0, 5000, true));
        AiConnectivityTester tester = new AiConnectivityTester(registry, new AiCallExecutor(recorder));

        AiConnectivityTester.ProbeResult result = tester.probe(activeChat.get());

        assertTrue(result.success(), "stream probe failed: " + result.failureCategory());
        assertEquals("local-stream-model", result.observedModel());
        assertEquals(200, result.httpStatus());
        assertEquals(0, result.retryCount());
    }

    @Test
    void hotSwitchLetsInFlightOldLeaseFinishAndNewRequestsUseNewVersionWithRotatedKey() throws Exception {
        CountDownLatch firstRequestArrived = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        List<String> authHeaders = new CopyOnWriteArrayList<>();
        List<String> requestBodies = new CopyOnWriteArrayList<>();
        server.createContext("/v1/chat/completions", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requestBodies.add(body);
            authHeaders.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
            if (authHeaders.size() == 1) {
                firstRequestArrived.countDown();
                try {
                    releaseFirst.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
            respond(exchange, 200, "application/json", chatSuccess("local-chat", "done"));
        });
        AiModelConfigVersion v1 = chatVersion(101L, 1, "local-chat", OLD_KEY, 0, 5000, false);
        AiModelConfigVersion v2 = chatVersion(102L, 2, "local-chat", NEW_KEY, 0, 5000, false);
        activeChat.set(v1);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<AiCallResult<String>> first = pool.submit(
                    () -> callActive(AiModelType.CHAT, AiCallPurpose.ANSWER_GENERATION, "first"));
            assertTrue(firstRequestArrived.await(5, TimeUnit.SECONDS));
            activeChat.set(v2);
            registry.onActivated(AiModelType.CHAT, 101L, 102L, false);

            // 在途旧请求仍使用旧版本/旧密钥
            releaseFirst.countDown();
            AiCallResult<String> firstResult = first.get(5, TimeUnit.SECONDS);
            assertTrue(firstResult.success(), "in-flight old lease should finish: " + firstResult.failureCategory());
            assertEquals(101L, firstResult.configVersionId());

            // 新请求走新版本与新密钥
            AiCallResult<String> second = callActive(AiModelType.CHAT, AiCallPurpose.ANSWER_GENERATION, "second");
            assertTrue(second.success(), "new lease should use new version: " + second.failureCategory());
            assertEquals(102L, second.configVersionId());

            assertEquals(2, authHeaders.size());
            assertTrue(authHeaders.get(0).contains(OLD_KEY));
            assertFalse(authHeaders.get(0).contains(NEW_KEY));
            assertTrue(authHeaders.get(1).contains(NEW_KEY));
            assertFalse(authHeaders.get(1).contains(OLD_KEY));
            assertTrue(requestBodies.get(0).contains("first"));
            assertTrue(requestBodies.get(1).contains("second"));
            assertEquals(1, registry.cachedInstanceCount());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void emergencyRevokeCancelsInFlightAndDiscardsLateResult() throws Exception {
        CountDownLatch requestArrived = new CountDownLatch(1);
        server.createContext("/v1/chat/completions", exchange -> {
            readBody(exchange);
            requestArrived.countDown();
            try {
                Thread.sleep(1000);
                respond(exchange, 200, "application/json", chatSuccess("local-chat", "late-completion"));
            } catch (IOException | InterruptedException ignored) {
                // request cancelled by client
            }
        });
        AiModelConfigVersion version = chatVersion(101L, 1, "local-chat", OLD_KEY, 0, 5000, false);
        version.setStatus("DRAFT");
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<AiCallResult<String>> future = pool.submit(() -> new AiCallExecutor(recorder).execute(
                    AiModelType.CHAT, AiCallPurpose.ADMIN_CONNECTIVITY_TEST, "connectivity-probe", null,
                    () -> registry.acquireEphemeral(version, 5000, 0),
                    lease -> callChat(lease, "probe")));
            assertTrue(requestArrived.await(5, TimeUnit.SECONDS));
            assertEquals(1, registry.ephemeralInstanceCount());

            registry.revokeAll();
            assertTrue(registry.ephemeralInstanceCount() == 0);

            AiCallResult<String> result = future.get(5, TimeUnit.SECONDS);
            assertFalse(result.success());
            assertEquals(AiFailureCategory.CANCELLED, result.failureCategory());
            assertNull(result.value());

            ArgumentCaptor<AiInvocationLog> captor = ArgumentCaptor.forClass(AiInvocationLog.class);
            verify(recorder).record(captor.capture());
            assertFalse(captor.getValue().getSuccess());
            assertEquals("CANCELLED", captor.getValue().getFailureCategory());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void singleModelDisableCancelsInFlightCachedCallAndDiscardsLateResult() throws Exception {
        CountDownLatch requestArrived = new CountDownLatch(1);
        CountDownLatch releaseServer = new CountDownLatch(1);
        server.createContext("/v1/chat/completions", exchange -> {
            readBody(exchange);
            requestArrived.countDown();
            try {
                releaseServer.await(5, TimeUnit.SECONDS);
                respond(exchange, 200, "application/json", chatSuccess("local-chat", "late-after-disable"));
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            } catch (IOException ignored) {
                // client already cancelled
            }
        });
        activeChat.set(chatVersion(101L, 1, "local-chat", OLD_KEY, 0, 5000, false));
        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<AiCallResult<String>> future = pool.submit(
                    () -> callActive(AiModelType.CHAT, AiCallPurpose.ANSWER_GENERATION, "inflight"));
            assertTrue(requestArrived.await(5, TimeUnit.SECONDS));
            assertEquals(1, registry.cachedInstanceCount());

            registry.revokeConfig(5L);
            assertEquals(0, registry.cachedInstanceCount());

            AiCallResult<String> result = future.get(5, TimeUnit.SECONDS);
            assertFalse(result.success());
            assertEquals(AiFailureCategory.CANCELLED, result.failureCategory());
            assertNull(result.value());

            ArgumentCaptor<AiInvocationLog> captor = ArgumentCaptor.forClass(AiInvocationLog.class);
            verify(recorder).record(captor.capture());
            assertEquals(5L, captor.getValue().getConfigId());
            assertEquals(101L, captor.getValue().getConfigVersionId());
            assertFalse(captor.getValue().getSuccess());
            assertEquals("CANCELLED", captor.getValue().getFailureCategory());
        } finally {
            releaseServer.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void concurrentStreamingCallsCancelOnlyTargetCallViaTraceHeaderWithoutLeakingHeader() throws Exception {
        CountDownLatch arrived = new CountDownLatch(2);
        CountDownLatch release = new CountDownLatch(1);
        List<String> seenTraceHeaders = new CopyOnWriteArrayList<>();
        String firstChunk = "data: {\"id\":\"chatcmpl-stream\",\"object\":\"chat.completion.chunk\","
                + "\"created\":123,\"model\":\"local-stream-model\",\"choices\":[{\"index\":0,"
                + "\"delta\":{\"role\":\"assistant\",\"content\":\"held-\"},\"finish_reason\":null}]}\n\n";
        String lastChunk = "data: {\"id\":\"chatcmpl-stream\",\"object\":\"chat.completion.chunk\","
                + "\"created\":123,\"model\":\"local-stream-model\",\"choices\":[{\"index\":0,"
                + "\"delta\":{\"content\":\"done\"},\"finish_reason\":\"stop\"}],"
                + "\"usage\":{\"prompt_tokens\":3,\"completion_tokens\":2,\"total_tokens\":5}}\n\ndata: [DONE]\n\n";
        server.createContext("/v1/chat/completions", exchange -> {
            readBody(exchange);
            seenTraceHeaders.add(String.valueOf(exchange.getRequestHeaders().getFirst("X-LearnLoop-Call-Trace")));
            exchange.getResponseHeaders().add("Content-Type", "text/event-stream");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(firstChunk.getBytes(StandardCharsets.UTF_8));
                out.flush();
                arrived.countDown();
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
                out.write(lastChunk.getBytes(StandardCharsets.UTF_8));
                out.flush();
            } catch (IOException ignored) {
                // cancelled client may close the stream; still unblock peer test below
                try {
                    release.await(5, TimeUnit.SECONDS);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        activeChat.set(chatVersion(101L, 1, "local-stream-model", OLD_KEY, 0, 5000, true));
        AiCallControl control1 = new AiCallControl();
        AiCallControl control2 = new AiCallControl();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            Future<AiCallResult<String>> first = pool.submit(() -> new AiCallExecutor(recorder).execute(
                    AiModelType.CHAT, AiCallPurpose.ANSWER_GENERATION, "qa-stream", "turn-1",
                    () -> registry.acquire(AiModelType.CHAT),
                    lease -> streamChat(lease, control1, "stream-one"), control1));
            Future<AiCallResult<String>> second = pool.submit(() -> new AiCallExecutor(recorder).execute(
                    AiModelType.CHAT, AiCallPurpose.ANSWER_GENERATION, "qa-stream", "turn-2",
                    () -> registry.acquire(AiModelType.CHAT),
                    lease -> streamChat(lease, control2, "stream-two"), control2));
            assertTrue(arrived.await(5, TimeUnit.SECONDS));
            control1.cancel();
            AiCallResult<String> cancelled = first.get(5, TimeUnit.SECONDS);
            assertFalse(cancelled.success());
            assertEquals(AiFailureCategory.CANCELLED, cancelled.failureCategory());
            assertNull(cancelled.value());
            assertFalse(second.isDone(), "cancelling one stream must not cancel the other active stream");
            release.countDown();
            AiCallResult<String> succeeded = second.get(5, TimeUnit.SECONDS);
            assertTrue(succeeded.success(), "second stream should succeed: " + succeeded.failureCategory());
            assertTrue(succeeded.value().contains("held-"));
            assertTrue(succeeded.value().contains("done"));
            assertEquals(2, seenTraceHeaders.size());
            for (String header : seenTraceHeaders) {
                assertEquals("null", header, "internal trace header must not be sent to the provider");
            }
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    private static AiCallOutput<String> streamChat(ModelLease lease, AiCallControl control, String text) {
        OpenAiChatOptions options = OpenAiChatOptions.builder()
                .timeout(Duration.ofSeconds(5))
                .customHeaders(Map.of(RestrictedHttpClient.CALL_TRACE_HEADER, control.traceId()))
                .build();
        List<ChatResponse> chunks = lease.chatModel().stream(new Prompt(text, options)).collectList().block();
        StringBuilder out = new StringBuilder();
        if (chunks != null) {
            for (ChatResponse chunk : chunks) {
                if (chunk != null && chunk.getResult() != null && chunk.getResult().getOutput() != null
                        && chunk.getResult().getOutput().getText() != null) {
                    out.append(chunk.getResult().getOutput().getText());
                }
            }
        }
        return new AiCallOutput<>(out.toString(), null, null, null);
    }

    @Test
    void invocationLogFailureDoesNotChangeCallerResultOrLeakProviderDetail() throws Exception {
        server.createContext("/v1/chat/completions", exchange -> {
            readBody(exchange);
            respond(exchange, 200, "application/json", chatSuccess("local-chat", "ok"));
        });
        activeChat.set(chatVersion(101L, 1, "local-chat", OLD_KEY, 0, 5000, false));
        doThrow(new IllegalStateException("db down")).when(recorder).record(any(AiInvocationLog.class));

        AiCallResult<String> result = callActive(AiModelType.CHAT, AiCallPurpose.ANSWER_GENERATION, "hello");

        assertTrue(result.success());
        assertEquals("ok", result.value());
        assertNotNull(result.traceId());
    }
}
