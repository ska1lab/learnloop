package cn.learnloop.system.ai.service.model;

import com.openai.core.RequestOptions;
import com.openai.core.Timeout;
import com.openai.core.http.Headers;
import com.openai.core.http.HttpClient;
import com.openai.core.http.HttpMethod;
import com.openai.core.http.HttpRequest;
import com.openai.core.http.HttpRequestBody;
import com.openai.core.http.HttpResponse;
import com.openai.errors.OpenAIIoException;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.Dns;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import okhttp3.ResponseBody;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.InetAddress;
import java.net.Proxy;
import java.net.UnknownHostException;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 受控出站 HttpClient（供官方 OpenAI SDK 使用，不依赖 {@code OpenAiSetup} 的默认客户端）。
 * <p>安全约束：禁止重定向（3xx 直接失败为 {@link AiRedirectBlockedException}）、禁用系统代理、
 * 每次建连前通过 {@link AiOutboundPolicy} 校验 DNS 解析出的全部地址、发送前再次校验请求 URL 与 base URL 前缀；
 * 无凭据目标剥离 Authorization 头。实例可被 {@link #revoke()} 取消全部在途调用。</p>
 */
public class RestrictedHttpClient implements HttpClient {

    /**
     * 仅用于在 SDK 异步/流式线程之间传递调用追踪标识；发送前会从出站请求头中移除，不会泄露给供应商。
     */
    public static final String CALL_TRACE_HEADER = "X-LearnLoop-Call-Trace";

    private static final ThreadLocal<AiCallTrace> CURRENT_TRACE = new ThreadLocal<>();

    private final AiOutboundPolicy policy;
    private final String normalizedBaseUrl;
    private final boolean keyless;
    private final int defaultTimeoutMs;
    private final OkHttpClient baseClient;
    private final CallTracker tracker = new CallTracker();
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private final Map<String, AiCallTrace> activeTraceById = new ConcurrentHashMap<>();
    private final Set<AiCallTrace> activeTraces = ConcurrentHashMap.newKeySet();

    public RestrictedHttpClient(AiOutboundPolicy policy,
                                String normalizedBaseUrl,
                                boolean keyless,
                                int defaultTimeoutMs) {
        this.policy = policy;
        this.normalizedBaseUrl = normalizedBaseUrl;
        this.keyless = keyless;
        this.defaultTimeoutMs = defaultTimeoutMs;
        Dns validatingDns = hostname -> policy.resolveAndValidate(hostname);
        this.baseClient = new OkHttpClient.Builder()
                .followRedirects(false)
                .followSslRedirects(false)
                .proxy(Proxy.NO_PROXY)
                .dns(validatingDns)
                .retryOnConnectionFailure(false)
                .connectTimeout(defaultTimeoutMs, TimeUnit.MILLISECONDS)
                .readTimeout(defaultTimeoutMs, TimeUnit.MILLISECONDS)
                .writeTimeout(defaultTimeoutMs, TimeUnit.MILLISECONDS)
                .callTimeout(defaultTimeoutMs, TimeUnit.MILLISECONDS)
                .build();
    }

    public static void bindTrace(AiCallTrace trace) {
        CURRENT_TRACE.set(trace);
    }

    public static void clearTrace() {
        CURRENT_TRACE.remove();
    }

    public void registerActiveTrace(AiCallTrace trace) {
        if (trace != null) {
            activeTraces.add(trace);
            activeTraceById.put(trace.traceId(), trace);
        }
    }

    public void unregisterActiveTrace(AiCallTrace trace) {
        if (trace != null) {
            activeTraces.remove(trace);
            activeTraceById.remove(trace.traceId(), trace);
        }
    }

    public boolean isRevoked() {
        return tracker.isRevoked();
    }

    /**
     * 取消所有在途请求并拒绝新请求；底层连接池保留至关闭时释放。
     */
    public void revoke() {
        for (AiCallTrace trace : activeTraces) {
            trace.markCancelled();
        }
        tracker.revoke();
    }

    /**
     * 仅取消指定追踪下的在途请求，不影响同一客户端上的其他调用。
     */
    public void cancelTrace(AiCallTrace trace) {
        tracker.cancelTrace(trace);
    }

    @Override
    public HttpResponse execute(HttpRequest request, RequestOptions requestOptions) {
        AiCallTrace trace = traceFor(request);
        Prepared prepared = prepare(request, requestOptions, trace);
        Call call = prepared.client().newCall(prepared.request());
        tracker.register(call, trace);
        try {
            Response response = call.execute();
            return handleResponse(call, response, trace);
        } catch (IOException ex) {
            tracker.unregister(call);
            if (tracker.isRevoked() || trace.isCancelled()) {
                throw new AiCallCancelledException();
            }
            AiOutboundBlockedException blocked = findCause(ex, AiOutboundBlockedException.class);
            if (blocked != null) {
                throw blocked;
            }
            if (!(ex instanceof InterruptedIOException) && call.isCanceled()) {
                throw new AiCallCancelledException();
            }
            throw new OpenAIIoException("AI transport failure", ex);
        } catch (RuntimeException ex) {
            tracker.unregister(call);
            throw ex;
        }
    }

    @Override
    public CompletableFuture<HttpResponse> executeAsync(HttpRequest request, RequestOptions requestOptions) {
        CompletableFuture<HttpResponse> future = new CompletableFuture<>();
        AiCallTrace trace = traceFor(request);
        Prepared prepared;
        try {
            prepared = prepare(request, requestOptions, trace);
        } catch (RuntimeException ex) {
            future.completeExceptionally(ex);
            return future;
        }
        Call call = prepared.client().newCall(prepared.request());
        try {
            tracker.register(call, trace);
        } catch (RuntimeException ex) {
            future.completeExceptionally(ex);
            return future;
        }
        future.whenComplete((value, error) -> {
            if (future.isCancelled()) {
                call.cancel();
                tracker.unregister(call);
            }
        });
        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call c, IOException e) {
                tracker.unregister(c);
                AiOutboundBlockedException blocked = findCause(e, AiOutboundBlockedException.class);
                if (tracker.isRevoked() || trace.isCancelled()) {
                    future.completeExceptionally(new AiCallCancelledException());
                } else if (blocked != null) {
                    future.completeExceptionally(blocked);
                } else if (!(e instanceof InterruptedIOException) && c.isCanceled()) {
                    future.completeExceptionally(new AiCallCancelledException());
                } else {
                    future.completeExceptionally(new OpenAIIoException("AI transport failure", e));
                }
            }

            @Override
            public void onResponse(Call c, Response response) {
                try {
                    HttpResponse wrapped = handleResponse(c, response, trace);
                    if (!future.complete(wrapped)) {
                        wrapped.close();
                    }
                } catch (RuntimeException ex) {
                    future.completeExceptionally(ex);
                }
            }
        });
        return future;
    }

    private Prepared prepare(HttpRequest request, RequestOptions requestOptions, AiCallTrace trace) {
        if (tracker.isRevoked() || closed.get() || (trace != null && trace.isCancelled())) {
            throw new AiCallCancelledException();
        }
        String url = request.url();
        policy.assertRequestAllowed(normalizedBaseUrl, url);
        trace.beginAttempt();
        int connectMs = timeoutMs(requestOptions, true);
        int readMs = timeoutMs(requestOptions, false);
        OkHttpClient callClient = baseClient.newBuilder()
                .connectTimeout(connectMs, TimeUnit.MILLISECONDS)
                .readTimeout(readMs, TimeUnit.MILLISECONDS)
                .writeTimeout(readMs, TimeUnit.MILLISECONDS)
                .callTimeout(timeoutMs(requestOptions, false), TimeUnit.MILLISECONDS)
                .build();
        Request okRequest = buildOkRequest(request, url);
        return new Prepared(callClient, okRequest);
    }

    private int timeoutMs(RequestOptions options, boolean connect) {
        if (options == null || options.getTimeout() == null) {
            return defaultTimeoutMs;
        }
        Timeout timeout = options.getTimeout();
        Duration duration = connect ? timeout.connect() : timeout.read();
        return resolveTimeoutMillis(duration, defaultTimeoutMs);
    }

    /**
     * SDK {@code Timeout.ZERO} 表示无限等待；传入 OkHttp 的 0 也会禁用超时。
     * 为防止绕过部署超时保护，零值/负值/缺失统一回退到 {@code defaultTimeoutMs}。
     */
    static int resolveTimeoutMillis(Duration duration, int defaultTimeoutMs) {
        if (duration == null || duration.isZero() || duration.isNegative()) {
            return defaultTimeoutMs;
        }
        long millis = duration.toMillis();
        if (millis <= 0) {
            return 1;
        }
        return (int) Math.min(Integer.MAX_VALUE, millis);
    }

    private Request buildOkRequest(HttpRequest request, String url) {
        Request.Builder builder = new Request.Builder().url(url);
        for (Map.Entry<String, List<String>> header : request.headers().asMap().entrySet()) {
            String name = header.getKey();
            String lower = name.toLowerCase(Locale.ROOT);
            if (lower.equals("host") || lower.equals("content-length") || lower.equals("connection")
                    || lower.equals("transfer-encoding") || lower.equals("accept-encoding")) {
                continue;
            }
            if (lower.equals(CALL_TRACE_HEADER.toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (keyless && lower.equals("authorization")) {
                continue;
            }
            if (lower.equals("content-type") && request.body() != null) {
                continue;
            }
            for (String value : header.getValue()) {
                builder.addHeader(name, value);
            }
        }
        HttpMethod method = request.method();
        RequestBody body = buildBody(request.body());
        if ("GET".equals(method.name()) || "HEAD".equals(method.name())) {
            builder.method(method.name(), null);
        } else if (body == null) {
            builder.method(method.name(), RequestBody.create(new byte[0], MediaType.parse("application/json")));
        } else {
            builder.method(method.name(), body);
        }
        return builder.build();
    }

    private RequestBody buildBody(HttpRequestBody body) {
        if (body == null) {
            return null;
        }
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            body.writeTo(out);
            byte[] bytes = out.toByteArray();
            MediaType mediaType = body.contentType() == null ? null : MediaType.parse(body.contentType());
            if (mediaType == null) {
                mediaType = MediaType.parse("application/json");
            }
            return RequestBody.create(bytes, mediaType);
        } catch (RuntimeException ex) {
            throw ex;
        }
    }

    private HttpResponse handleResponse(Call call, Response response, AiCallTrace trace) {
        int status = response.code();
        trace.recordStatus(status);
        if (status >= 300 && status < 400) {
            closeQuietly(response);
            tracker.unregister(call);
            throw new AiRedirectBlockedException();
        }
        return new OkHttpSdkResponse(call, response, tracker);
    }

    private AiCallTrace traceFor(HttpRequest request) {
        AiCallTrace current = CURRENT_TRACE.get();
        if (current != null) {
            return current;
        }
        // SDK 流式/异步调用会切换到 ForkJoin 线程，优先通过已注入的追踪头精确定位本次调用
        String traceId = traceHeader(request);
        if (traceId != null) {
            AiCallTrace traced = activeTraceById.get(traceId);
            if (traced != null) {
                return traced;
            }
        }
        // 兼容未携带追踪头的旧调用路径：仅当恰有一个在途调用时复用，避免错误归因
        if (activeTraces.size() == 1) {
            return activeTraces.iterator().next();
        }
        return new AiCallTrace(UUID.randomUUID().toString());
    }

    private static String traceHeader(HttpRequest request) {
        for (Map.Entry<String, List<String>> entry : request.headers().asMap().entrySet()) {
            if (CALL_TRACE_HEADER.equalsIgnoreCase(entry.getKey())
                    && entry.getValue() != null && !entry.getValue().isEmpty()) {
                return entry.getValue().get(0);
            }
        }
        return null;
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        for (AiCallTrace trace : activeTraces) {
            trace.markCancelled();
        }
        tracker.close();
        try {
            baseClient.connectionPool().evictAll();
        } catch (Exception ignored) {
            // 清理失败不抛出，避免影响停用响应
        }
        baseClient.dispatcher().executorService().shutdown();
        activeTraceById.clear();
        activeTraces.clear();
    }

    private static void closeQuietly(Response response) {
        try {
            response.close();
        } catch (Exception ignored) {
            // ignore
        }
    }

    private static <T extends Throwable> T findCause(Throwable ex, Class<T> type) {
        Throwable current = ex;
        int depth = 0;
        while (current != null && depth < 12) {
            if (type.isInstance(current)) {
                return type.cast(current);
            }
            current = current.getCause();
            depth++;
        }
        return null;
    }

    private record Prepared(OkHttpClient client, Request request) {
    }

    /**
     * 追踪在途 OkHttp Call，支持 revoke 时全部取消并防止撤销后登记新请求。
     */
    static final class CallTracker {
        private final Map<Call, AiCallTrace> activeCalls = new ConcurrentHashMap<>();
        private volatile boolean revoked;

        void register(Call call, AiCallTrace trace) {
            if (revoked || (trace != null && trace.isCancelled())) {
                call.cancel();
                throw new AiCallCancelledException();
            }
            if (trace != null) {
                activeCalls.put(call, trace);
            }
            if (revoked || (trace != null && trace.isCancelled())) {
                activeCalls.remove(call);
                call.cancel();
                throw new AiCallCancelledException();
            }
        }

        void unregister(Call call) {
            activeCalls.remove(call);
        }

        void cancelTrace(AiCallTrace trace) {
            if (trace == null) {
                return;
            }
            trace.markCancelled();
            for (Map.Entry<Call, AiCallTrace> entry : activeCalls.entrySet()) {
                if (entry.getValue() == trace) {
                    try {
                        entry.getKey().cancel();
                    } catch (Exception ignored) {
                        // ignore
                    }
                }
            }
        }

        boolean isRevoked() {
            return revoked;
        }

        void revoke() {
            revoked = true;
            cancelActive();
        }

        void close() {
            revoked = true;
            cancelActive();
            activeCalls.clear();
        }

        private void cancelActive() {
            for (Call call : activeCalls.keySet()) {
                try {
                    call.cancel();
                } catch (Exception ignored) {
                    // ignore
                }
            }
        }
    }

    /**
     * SDK HttpResponse 适配：关闭响应时释放 OkHttp 响应并注销 Call。
     */
    private static final class OkHttpSdkResponse implements HttpResponse {
        private final Call call;
        private final Response response;
        private final CallTracker tracker;
        private final Headers headers;
        private final InputStream body;
        private final AtomicBoolean closed = new AtomicBoolean(false);

        private OkHttpSdkResponse(Call call, Response response, CallTracker tracker) {
            this.call = call;
            this.response = response;
            this.tracker = tracker;
            Headers.Builder builder = Headers.builder();
            response.headers().toMultimap().forEach(builder::put);
            this.headers = builder.build();
            ResponseBody responseBody = response.body();
            this.body = responseBody == null ? new ByteArrayInputStream(new byte[0]) : responseBody.byteStream();
        }

        @Override
        public int statusCode() {
            return response.code();
        }

        @Override
        public Headers headers() {
            return headers;
        }

        @Override
        public InputStream body() {
            return body;
        }

        @Override
        public void close() {
            if (!closed.compareAndSet(false, true)) {
                return;
            }
            tracker.unregister(call);
            try {
                response.close();
            } catch (Exception ignored) {
                // ignore
            }
        }
    }
}
