package cn.learnloop.system.system.service.auth;

import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.mapper.SysAuditMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.net.InetAddress;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 安全审计日志与可靠补偿表服务。
 * <p>严格白名单脱敏，禁止记录密码、令牌、受限凭据及其摘要。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditLogService {

    private static final Set<String> ALLOWED_DETAIL_KEYS = Set.of(
            "username", "reason", "clientType", "path", "origin", "evictedSessionId",
            "revokedSessionId", "roleCode", "oldUsername", "newUsername", "count",
            "total", "successCount", "errorCount", "studentCount", "teacherCount",
            "updatedFields", "userType", "oldStatus", "newStatus", "roles",
            "courseId", "courseNo", "action", "oldCourseStatus", "newCourseStatus",
            "memberRole", "operationId", "resourceType", "skippedCount", "failedCount",
            "invitationVersion", "validForSeconds", "invitationState",
            "createdChapterCount", "createdPointCount",
            "taskId", "taskVersion", "requirement", "assignedCount", "completedCount", "knowledgePointCount",
            "source", "snapshotId", "sequenceNo", "metricVersion", "scope",
            "overviewRowCount", "studentRowCount", "taskRowCount", "knowledgeRowCount",
            "modelType", "configId", "versionNo", "changedFields", "testOutcome",
            "failureCategory", "spaceId", "previousSpaceId", "credentialAction", "globalDisabled",
            "jobId", "materialId", "versionId", "jobKind", "targetState",
            "enqueuedCount",
            "draftId", "runId", "draftStatus", "decision", "modified", "scene",
            "invalidatedReason", "evaluationId", "submissionId", "studentId", "score",
            "previousScore", "feedbackChanged", "evaluationVersion", "planId", "planVersion"
    );

    private static final Object OUTBOX_FLUSH_SYNC_KEY = new Object();

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final SysAuditMapper sysAuditMapper;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;

    /**
     * 与当前业务事务同提交（写入失败则回滚业务操作）。
     */
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public String recordInCurrentTx(AuditEventType eventType,
                                    Long actorUserId,
                                    Long targetUserId,
                                    Long sessionId,
                                    String clientType,
                                    String ipAddress,
                                    boolean success,
                                    String reasonCode,
                                    Map<String, Object> detail) {
        return insertAuditEvent(eventType, actorUserId, targetUserId, sessionId, clientType, ipAddress,
                success, reasonCode, detail);
    }

    /**
     * 独立事务记录（登录失败、限流、拒绝访问等）；审计失败不阻断拒绝结果。
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void recordIndependent(AuditEventType eventType,
                                  Long actorUserId,
                                  Long targetUserId,
                                  Long sessionId,
                                  String clientType,
                                  String ipAddress,
                                  boolean success,
                                  String reasonCode,
                                  Map<String, Object> detail) {
        try {
            insertAuditEvent(eventType, actorUserId, targetUserId, sessionId, clientType, ipAddress,
                    success, reasonCode, detail);
        } catch (Exception ex) {
            log.warn("[audit][independent write failed eventType={} err={}]", eventType, ex.getClass().getSimpleName());
        }
    }

    /**
     * 独立事务严格记录：写入失败时向上抛出并回滚该独立事务（供导出等“先审计成功再交付”场景）。
     * <p>调用方必须确保当前无外层业务事务，使本方法经代理以 {@code REQUIRES_NEW} 独立提交。</p>
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW, rollbackFor = Exception.class)
    public void recordIndependentStrict(AuditEventType eventType,
                                        Long actorUserId,
                                        Long targetUserId,
                                        Long sessionId,
                                        String clientType,
                                        String ipAddress,
                                        boolean success,
                                        String reasonCode,
                                        Map<String, Object> detail) {
        insertAuditEvent(eventType, actorUserId, targetUserId, sessionId, clientType, ipAddress,
                success, reasonCode, detail);
    }

    private String insertAuditEvent(AuditEventType eventType,
                                    Long actorUserId,
                                    Long targetUserId,
                                    Long sessionId,
                                    String clientType,
                                    String ipAddress,
                                    boolean success,
                                    String reasonCode,
                                    Map<String, Object> detail) {
        String eventId = UUID.randomUUID().toString();
        LocalDateTime occurredAt = LocalDateTime.now(ZoneOffset.UTC);
        sysAuditMapper.insertAuditLogIgnoreDuplicate(
                eventId,
                eventType.name(),
                actorUserId,
                targetUserId,
                sessionId,
                clientType,
                sanitizeIp(ipAddress),
                success ? "SUCCESS" : "FAILURE",
                reasonCode,
                serializeSanitizedDetail(detail),
                occurredAt
        );
        return eventId;
    }

    /**
     * 紧急收权/撤销类事件与待补偿表同事务提交；补偿写入失败则整个撤销事务回滚。
     */
    @Transactional(propagation = Propagation.MANDATORY, rollbackFor = Exception.class)
    public String enqueueOutboxInCurrentTx(AuditEventType eventType,
                                           Long actorUserId,
                                           Long targetUserId,
                                           Long sessionId,
                                           String clientType,
                                           String ipAddress,
                                           boolean success,
                                           String reasonCode,
                                           Map<String, Object> detail) {
        String eventId = UUID.randomUUID().toString();
        Instant now = Instant.now();
        LocalDateTime nowUtc = LocalDateTime.ofInstant(now, ZoneOffset.UTC);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("eventId", eventId);
        payload.put("eventType", eventType.name());
        payload.put("actorUserId", actorUserId);
        payload.put("targetUserId", targetUserId);
        payload.put("sessionId", sessionId);
        payload.put("clientType", clientType);
        payload.put("ipAddress", sanitizeIp(ipAddress));
        payload.put("result", success ? "SUCCESS" : "FAILURE");
        payload.put("reasonCode", reasonCode);
        payload.put("detail", sanitizeDetail(detail));
        payload.put("occurredAt", now.toString());

        String payloadJson = objectMapper.writeValueAsString(payload);
        sysAuditMapper.insertOutbox(eventId, eventType.name(), payloadJson, nowUtc, nowUtc);
        return eventId;
    }

    /**
     * 在当前事务提交后合并执行一次尽力 outbox 补写（同一事务多次调用仅注册一次同步回调）。
     * <p>事务回滚时不执行；补写失败仅记录脱敏告警，留待 {@link AuditOutboxScheduler} 定时幂等重试。</p>
     */
    public void scheduleOutboxFlushAfterCommit(int batchSize) {
        int safeBatchSize = Math.max(1, batchSize);
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            flushOutboxBestEffort(safeBatchSize);
            return;
        }
        Object existing = TransactionSynchronizationManager.getResource(OUTBOX_FLUSH_SYNC_KEY);
        if (existing instanceof PendingOutboxFlush pending) {
            pending.raiseBatchSize(safeBatchSize);
            return;
        }
        PendingOutboxFlush pending = new PendingOutboxFlush(safeBatchSize);
        TransactionSynchronizationManager.bindResource(OUTBOX_FLUSH_SYNC_KEY, pending);
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void afterCommit() {
                flushOutboxBestEffort(pending.batchSize);
            }

            @Override
            public void afterCompletion(int status) {
                TransactionSynchronizationManager.unbindResourceIfPossible(OUTBOX_FLUSH_SYNC_KEY);
            }
        });
    }

    private void flushOutboxBestEffort(int batchSize) {
        try {
            flushOutboxBatch(batchSize);
        } catch (Exception ex) {
            log.warn("[audit][afterCommit outbox flush failed err={}]", ex.getClass().getSimpleName());
        }
    }

    private static final class PendingOutboxFlush {
        private int batchSize;

        private PendingOutboxFlush(int batchSize) {
            this.batchSize = batchSize;
        }

        private void raiseBatchSize(int candidate) {
            if (candidate > this.batchSize) {
                this.batchSize = candidate;
            }
        }
    }

    /**
     * 按 event_id 幂等补写待补偿审计事件。
     * <p>每条记录在独立的 {@code REQUIRES_NEW} 事务内通过 {@code FOR UPDATE SKIP LOCKED} 认领处理，
     * 确保多实例并发安全且单条失败不会回滚其他健康记录。</p>
     */
    public int flushOutboxBatch(int limit) {
        if (limit <= 0) {
            return 0;
        }
        TransactionTemplate requiresNew = new TransactionTemplate(transactionManager);
        requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        int flushed = 0;

        for (int i = 0; i < limit; i++) {
            OutboxAttemptOutcome outcome = requiresNew.execute(status -> {
                LocalDateTime nowUtc = LocalDateTime.now(ZoneOffset.UTC);
                List<Map<String, Object>> due = sysAuditMapper.selectDueOutbox(nowUtc, 1);
                if (due == null || due.isEmpty()) {
                    return OutboxAttemptOutcome.none();
                }
                Map<String, Object> row = due.getFirst();
                Long id = ((Number) row.get("id")).longValue();
                int retryCount = row.get("retry_count") instanceof Number n ? n.intValue() : 0;
                String payloadJson = String.valueOf(row.get("payload_json"));
                try {
                    replaySingleRow(id, payloadJson);
                    return OutboxAttemptOutcome.flushed(id);
                } catch (Exception ex) {
                    status.setRollbackOnly();
                    log.warn("[audit][outbox replay failed id={} err={}]", id, ex.getClass().getSimpleName());
                    return OutboxAttemptOutcome.failed(id, retryCount);
                }
            });

            if (outcome == null || outcome.status() == OutboxAttemptStatus.NONE) {
                break;
            }
            if (outcome.status() == OutboxAttemptStatus.FLUSHED) {
                flushed++;
            } else {
                long backoffSeconds = Math.min(300L, 5L * (1L << Math.min(outcome.retryCount(), 6)));
                LocalDateTime nextRetryAt = LocalDateTime.now(ZoneOffset.UTC).plusSeconds(backoffSeconds);
                Long failedId = outcome.id();
                try {
                    requiresNew.executeWithoutResult(status -> sysAuditMapper.markOutboxRetry(failedId, nextRetryAt));
                } catch (Exception ex) {
                    log.warn("[audit][outbox retry mark failed id={} err={}]", failedId, ex.getClass().getSimpleName());
                    break;
                }
            }
        }
        return flushed;
    }

    private void replaySingleRow(Long id, String payloadJson) {
        Map<String, Object> payload = objectMapper.readValue(payloadJson, MAP_TYPE);
        String eventId = String.valueOf(payload.get("eventId"));
        String eventType = String.valueOf(payload.get("eventType"));
        Long actorUserId = asLong(payload.get("actorUserId"));
        Long targetUserId = asLong(payload.get("targetUserId"));
        Long sessionId = asLong(payload.get("sessionId"));
        String clientType = asString(payload.get("clientType"));
        String ipAddress = sanitizeIp(asString(payload.get("ipAddress")));
        String result = asString(payload.get("result"));
        String reasonCode = asString(payload.get("reasonCode"));
        @SuppressWarnings("unchecked")
        Map<String, Object> detail = payload.get("detail") instanceof Map<?, ?> m
                ? (Map<String, Object>) m
                : Map.of();
        LocalDateTime occurredAt = LocalDateTime.ofInstant(
                Instant.parse(String.valueOf(payload.get("occurredAt"))),
                ZoneOffset.UTC
        );
        sysAuditMapper.insertAuditLogIgnoreDuplicate(
                eventId, eventType, actorUserId, targetUserId, sessionId,
                clientType, ipAddress, result == null ? "SUCCESS" : result,
                reasonCode, serializeSanitizedDetail(detail), occurredAt
        );
        sysAuditMapper.deleteOutbox(id);
    }

    private enum OutboxAttemptStatus {
        NONE, FLUSHED, FAILED
    }

    private record OutboxAttemptOutcome(OutboxAttemptStatus status, Long id, int retryCount) {
        static OutboxAttemptOutcome none() {
            return new OutboxAttemptOutcome(OutboxAttemptStatus.NONE, null, 0);
        }

        static OutboxAttemptOutcome flushed(Long id) {
            return new OutboxAttemptOutcome(OutboxAttemptStatus.FLUSHED, id, 0);
        }

        static OutboxAttemptOutcome failed(Long id, int retryCount) {
            return new OutboxAttemptOutcome(OutboxAttemptStatus.FAILED, id, retryCount);
        }
    }

    public Map<String, Object> sanitizeDetail(Map<String, Object> raw) {
        Map<String, Object> safe = new LinkedHashMap<>();
        if (raw == null || raw.isEmpty()) {
            return safe;
        }
        for (Map.Entry<String, Object> entry : raw.entrySet()) {
            String key = entry.getKey();
            if (key == null || !ALLOWED_DETAIL_KEYS.contains(key)) {
                continue;
            }
            String lower = key.toLowerCase(Locale.ROOT);
            if (lower.contains("password") || lower.contains("token") || lower.contains("secret") || lower.contains("hash")) {
                continue;
            }
            Object val = entry.getValue();
            if (val == null || val instanceof Number || val instanceof Boolean || val instanceof String) {
                safe.put(key, val);
            }
        }
        return safe;
    }

    private String serializeSanitizedDetail(Map<String, Object> detail) {
        return objectMapper.writeValueAsString(sanitizeDetail(detail));
    }

    public static String sanitizeIp(String rawIp) {
        if (rawIp == null || rawIp.isBlank()) {
            return null;
        }
        String candidate = rawIp.strip();
        if (candidate.length() > 45 || !candidate.matches("[0-9a-fA-F:.]+")) {
            return null;
        }
        try {
            return InetAddress.getByName(candidate).getHostAddress();
        } catch (Exception ex) {
            return null;
        }
    }

    private static Long asLong(Object val) {
        return val instanceof Number n ? n.longValue() : null;
    }

    private static String asString(Object val) {
        return val == null ? null : String.valueOf(val);
    }
}
