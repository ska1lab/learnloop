package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.domain.entity.AiInvocationLog;
import cn.learnloop.system.ai.domain.enums.AiCallPurpose;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.service.monitoring.AiFailureClassifier;
import cn.learnloop.system.ai.service.monitoring.AiInvocationRecorder;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.function.Function;

/**
 * 统一封装模型调用：租约获取、追踪、异常脱敏分类、结果交付复核与调用明细落库。
 * <p>调用明细为独立短事务、尽力写入；写入失败仅输出脱敏异常类名，不改变调用结果，也不记录任何请求/响应正文或凭据。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AiCallExecutor {

    private final AiInvocationRecorder invocationRecorder;

    @FunctionalInterface
    public interface LeaseProvider {
        ModelLease acquire();
    }

    public <T> AiCallResult<T> execute(AiModelType expectedType,
                                       AiCallPurpose purpose,
                                       String taskRef,
                                       String turnRef,
                                       LeaseProvider leaseProvider,
                                       Function<ModelLease, AiCallOutput<T>> call) {
        return execute(expectedType, purpose, taskRef, turnRef, leaseProvider, call, null);
    }

    public <T> AiCallResult<T> execute(AiModelType expectedType,
                                       AiCallPurpose purpose,
                                       String taskRef,
                                       String turnRef,
                                       LeaseProvider leaseProvider,
                                       Function<ModelLease, AiCallOutput<T>> call,
                                       AiCallControl control) {
        String traceId = UUID.randomUUID().toString();
        LocalDateTime startedAt = LocalDateTime.now(ZoneOffset.UTC);
        long startNanos = System.nanoTime();
        ModelLease lease = null;
        AiCallTrace trace = null;
        Long configId = null;
        Long versionId = null;
        AiModelType modelType = expectedType;
        try {
            if (control != null && control.isCancelled()) {
                return AiCallResult.failure(AiFailureCategory.CANCELLED, traceId, 0, null, 0L,
                        expectedType, null, null);
            }
            try {
                lease = leaseProvider.acquire();
            } catch (AiLeaseUnavailableException ex) {
                long duration = elapsedMs(startNanos);
                AiModelType failedType = ex.getModelType() != null ? ex.getModelType() : expectedType;
                recordInvocation(ex.getConfigId(), ex.getVersionId(), failedType, purpose, traceId,
                        taskRef, turnRef, startedAt, duration, false, ex.getCategory(), 0, null, null, null, null);
                return AiCallResult.failure(ex.getCategory(), traceId, 0, null, duration,
                        ex.getModelType(), ex.getConfigId(), ex.getVersionId());
            } catch (RuntimeException ex) {
                long duration = elapsedMs(startNanos);
                AiFailureCategory category = AiFailureClassifier.classify(ex);
                return AiCallResult.failure(category, traceId, 0, null, duration, expectedType, null, null);
            }
            if (lease == null) {
                long duration = elapsedMs(startNanos);
                return AiCallResult.failure(AiFailureCategory.MODEL_UNAVAILABLE, traceId, 0, null, duration,
                        expectedType, null, null);
            }
            configId = lease.configId();
            versionId = lease.versionId();
            modelType = lease.modelType();
            if (expectedType != null && modelType != expectedType) {
                long duration = elapsedMs(startNanos);
                recordInvocation(configId, versionId, modelType, purpose, traceId, taskRef, turnRef,
                        startedAt, duration, false, AiFailureCategory.MODEL_UNAVAILABLE, 0, null, null, null, null);
                return AiCallResult.failure(AiFailureCategory.MODEL_UNAVAILABLE, traceId, 0, null, duration,
                        modelType, configId, versionId);
            }
            trace = new AiCallTrace(traceId);
            RestrictedHttpClient transport = lease.transport();
            transport.registerActiveTrace(trace);
            RestrictedHttpClient.bindTrace(trace);
            if (control != null) {
                final AiCallTrace currentTrace = trace;
                final RestrictedHttpClient currentTransport = transport;
                control.bindTraceId(traceId);
                control.attach(() -> currentTransport.cancelTrace(currentTrace));
            }
            boolean success = false;
            AiFailureCategory failure = null;
            AiCallOutput<T> output = null;
            T value = null;
            try {
                if (!lease.isDeliverable() || (control != null && control.isCancelled())) {
                    failure = AiFailureCategory.CANCELLED;
                } else {
                    AiCallOutput<T> candidate = call.apply(lease);
                    if (!lease.isDeliverable() || transport.isRevoked()
                            || (control != null && control.isCancelled())) {
                        failure = AiFailureCategory.CANCELLED;
                    } else {
                        success = true;
                        output = candidate;
                        value = candidate == null ? null : candidate.value();
                    }
                }
            } catch (RuntimeException ex) {
                if (!lease.isDeliverable() || transport.isRevoked()
                        || (control != null && control.isCancelled())
                        || ex instanceof AiCallCancelledException) {
                    failure = AiFailureCategory.CANCELLED;
                } else {
                    failure = AiFailureClassifier.classify(ex);
                }
            }
            long duration = elapsedMs(startNanos);
            int retryCount = trace.retryCount();
            Integer httpStatus = trace.lastHttpStatus();
            Integer inputTokens = output == null ? null : sanitizeToken(output.inputTokens());
            Integer outputTokens = output == null ? null : sanitizeToken(output.outputTokens());
            Integer totalTokens = output == null ? null : sanitizeToken(output.totalTokens());
            recordInvocation(configId, versionId, modelType, purpose, traceId, taskRef, turnRef,
                    startedAt, duration, success, failure, retryCount, httpStatus,
                    inputTokens, outputTokens, totalTokens);
            if (success) {
                AiCallOutput<T> safeOutput = output == null
                        ? AiCallOutput.withUsage(value, inputTokens, outputTokens, totalTokens)
                        : new AiCallOutput<>(value, inputTokens, outputTokens, totalTokens);
                return AiCallResult.success(value, traceId, retryCount, httpStatus, duration, safeOutput,
                        modelType, configId, versionId);
            }
            return AiCallResult.failure(failure == null ? AiFailureCategory.UNKNOWN : failure, traceId,
                    retryCount, httpStatus, duration, modelType, configId, versionId);
        } finally {
            RestrictedHttpClient.clearTrace();
            if (control != null) {
                control.clearTraceId(traceId);
            }
            if (lease != null) {
                try {
                    if (trace != null) {
                        lease.transport().unregisterActiveTrace(trace);
                    }
                } catch (Exception ignored) {
                    // ignore trace cleanup failure
                }
                try {
                    lease.close();
                } catch (Exception ignored) {
                    // ignore lease close failure
                }
            }
        }
    }

    private void recordInvocation(Long configId,
                                  Long versionId,
                                  AiModelType modelType,
                                  AiCallPurpose purpose,
                                  String traceId,
                                  String taskRef,
                                  String turnRef,
                                  LocalDateTime startedAt,
                                  long durationMs,
                                  boolean success,
                                  AiFailureCategory failureCategory,
                                  int retryCount,
                                  Integer httpStatus,
                                  Integer inputTokens,
                                  Integer outputTokens,
                                  Integer totalTokens) {
        if (configId == null || versionId == null || modelType == null || purpose == null) {
            return;
        }
        try {
            AiInvocationLog entry = new AiInvocationLog();
            entry.setPurpose(purpose.name());
            entry.setModelType(modelType.name());
            entry.setConfigId(configId);
            entry.setConfigVersionId(versionId);
            entry.setTraceId(traceId);
            entry.setTaskRef(sanitizeRef(taskRef));
            entry.setTurnRef(sanitizeRef(turnRef));
            entry.setStartedAt(startedAt);
            entry.setDurationMs((int) Math.min(Integer.MAX_VALUE, Math.max(0, durationMs)));
            entry.setSuccess(success);
            entry.setFailureCategory(success ? null : (failureCategory == null ? AiFailureCategory.UNKNOWN.name() : failureCategory.name()));
            entry.setRetryCount(Math.max(0, retryCount));
            entry.setHttpStatus(httpStatus != null && httpStatus >= 100 && httpStatus <= 599 ? httpStatus : null);
            entry.setInputTokens(inputTokens);
            entry.setOutputTokens(outputTokens);
            entry.setTotalTokens(totalTokens);
            entry.setCreatedAt(LocalDateTime.now(ZoneOffset.UTC));
            invocationRecorder.record(entry);
        } catch (Exception ex) {
            log.warn("[ai][invocation log write failed traceId={} err={}]", traceId, ex.getClass().getSimpleName());
        }
    }

    private static Integer sanitizeToken(Integer tokens) {
        if (tokens == null) {
            return null;
        }
        return tokens >= 0 ? tokens : null;
    }

    private static String sanitizeRef(String ref) {
        if (ref == null) {
            return null;
        }
        String trimmed = ref.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        return trimmed.length() > 64 ? trimmed.substring(0, 64) : trimmed;
    }

    private static long elapsedMs(long startNanos) {
        return Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
    }
}
