package cn.learnloop.system.system.service.retention;

import cn.learnloop.system.system.mapper.SysAuditMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysSessionTokenMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class DataRetentionServiceTest {

    private static final Instant FIXED_INSTANT = Instant.parse("2026-12-25T00:00:00.123456789Z");
    private static final LocalDateTime EXPECTED_NOW = LocalDateTime.of(2026, 12, 25, 0, 0, 0, 123_456_000);

    @Mock
    private SysSessionTokenMapper sysSessionTokenMapper;
    @Mock
    private SysSessionMapper sysSessionMapper;
    @Mock
    private SysAuditMapper sysAuditMapper;
    @Mock
    private PlatformTransactionManager transactionManager;

    private DataRetentionProperties properties;
    private DataRetentionServiceImpl service;

    @BeforeEach
    void setUp() {
        lenient().when(transactionManager.getTransaction(any(TransactionDefinition.class)))
                .thenReturn(new SimpleTransactionStatus());
        properties = new DataRetentionProperties();
        properties.setBatchSize(3);
        properties.setMaxBatchesPerRun(2);
        properties.setSessionRetention(Duration.ofDays(30));
        properties.setAuditLogRetention(Duration.ofDays(180));
        Clock fixedClock = Clock.fixed(FIXED_INSTANT, ZoneOffset.UTC);
        service = new DataRetentionServiceImpl(
                sysSessionTokenMapper, sysSessionMapper, sysAuditMapper, properties, fixedClock, transactionManager);
    }

    @Test
    void validatesConfigurationProperties() {
        DataRetentionProperties valid = new DataRetentionProperties();
        valid.validate();

        DataRetentionProperties negSession = new DataRetentionProperties();
        negSession.setSessionRetention(Duration.ofSeconds(-1));
        assertThrows(IllegalArgumentException.class, negSession::validate);

        DataRetentionProperties negAudit = new DataRetentionProperties();
        negAudit.setAuditLogRetention(Duration.ofDays(-1));
        assertThrows(IllegalArgumentException.class, negAudit::validate);

        DataRetentionProperties zeroBatch = new DataRetentionProperties();
        zeroBatch.setBatchSize(0);
        assertThrows(IllegalArgumentException.class, zeroBatch::validate);

        DataRetentionProperties hugeBatch = new DataRetentionProperties();
        hugeBatch.setBatchSize(5001);
        assertThrows(IllegalArgumentException.class, hugeBatch::validate);

        DataRetentionProperties zeroMaxBatches = new DataRetentionProperties();
        zeroMaxBatches.setMaxBatchesPerRun(0);
        assertThrows(IllegalArgumentException.class, zeroMaxBatches::validate);

        DataRetentionProperties badZone = new DataRetentionProperties();
        badZone.setZone("Not/A_Zone");
        assertThrows(IllegalArgumentException.class, badZone::validate);

        DataRetentionProperties paddedZone = new DataRetentionProperties();
        paddedZone.setZone(" UTC ");
        assertThrows(IllegalArgumentException.class, paddedZone::validate);

        DataRetentionProperties badCron = new DataRetentionProperties();
        badCron.setCron("invalid cron");
        assertThrows(IllegalArgumentException.class, badCron::validate);

        DataRetentionProperties paddedCron = new DataRetentionProperties();
        paddedCron.setCron(" 0 30 3 * * * ");
        assertThrows(IllegalArgumentException.class, paddedCron::validate);
    }

    @Test
    void executesInStrictForeignKeyOrderWithExactCutoffsBatchCapAndIdempotency() {
        LocalDateTime sessionCutoff = EXPECTED_NOW.minusDays(30);
        LocalDateTime auditCutoff = EXPECTED_NOW.minusDays(180);

        // Tokens: batch 1 -> 3 (full), batch 2 -> 3 (full, hits maxBatchesPerRun=2 -> stops)
        when(sysSessionTokenMapper.deleteExpiredSessionTokensBatch(EXPECTED_NOW, 3)).thenReturn(3, 3, 0);
        // Sessions: batch 1 -> 2 (< batchSize=3 -> stops after 1 call)
        when(sysSessionMapper.deleteExpiredHistoricalSessionsBatch(EXPECTED_NOW, sessionCutoff, 3)).thenReturn(2, 0);
        // Audit logs: batch 1 -> 3, batch 2 -> 1 (< batchSize=3 -> stops)
        when(sysAuditMapper.deleteExpiredAuditLogsBatch(auditCutoff, 3)).thenReturn(3, 1, 0);

        RetentionCleanupResult first = service.cleanupAll();
        assertEquals(6L, first.tokensDeleted());
        assertEquals(2L, first.sessionsDeleted());
        assertEquals(4L, first.auditLogsDeleted());
        assertEquals(12L, first.totalDeleted());

        InOrder order = inOrder(sysSessionTokenMapper, sysSessionMapper, sysAuditMapper);
        order.verify(sysSessionTokenMapper, times(2)).deleteExpiredSessionTokensBatch(EXPECTED_NOW, 3);
        order.verify(sysSessionMapper, times(1)).deleteExpiredHistoricalSessionsBatch(EXPECTED_NOW, sessionCutoff, 3);
        order.verify(sysAuditMapper, times(2)).deleteExpiredAuditLogsBatch(auditCutoff, 3);

        // Repeated run is idempotent with zero side effects
        RetentionCleanupResult second = service.cleanupAll();
        assertEquals(0L, second.tokensDeleted());
        assertEquals(0L, second.sessionsDeleted());
        assertEquals(0L, second.auditLogsDeleted());
        assertEquals(0L, second.totalDeleted());

        // Never touches outbox deletion
        verify(sysAuditMapper, never()).deleteOutbox(any());
    }

    @Test
    void propagatesDatabaseExceptionInsteadOfSwallowingFailure() {
        when(sysSessionTokenMapper.deleteExpiredSessionTokensBatch(any(), anyInt()))
                .thenThrow(new QueryTimeoutException("pg down"));
        assertThrows(QueryTimeoutException.class, () -> service.cleanupAll());
    }
}
