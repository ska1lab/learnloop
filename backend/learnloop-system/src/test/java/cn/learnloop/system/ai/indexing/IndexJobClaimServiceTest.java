package cn.learnloop.system.ai.indexing;

import cn.learnloop.system.ai.indexing.config.IndexingProperties;
import cn.learnloop.system.ai.indexing.domain.entity.IndexJob;
import cn.learnloop.system.ai.indexing.mapper.IndexJobMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import cn.learnloop.system.ai.indexing.service.IndexJobClaimService;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class IndexJobClaimServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 1, 2, 3, 4, 5);

    @Test
    void successfulClaimMarksVersionIndexingInSameTransaction() {
        IndexJobMapper jobMapper = mock(IndexJobMapper.class);
        IndexStateMapper stateMapper = mock(IndexStateMapper.class);
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        IndexJobClaimService service = new IndexJobClaimService(
                jobMapper, stateMapper, new IndexingProperties(), clock, transactionManager());
        IndexJob candidate = job(11L, 3L, 7L, 1);

        when(jobMapper.countRunningGlobal()).thenReturn(0L);
        when(jobMapper.selectClaimCandidates(NOW, 100)).thenReturn(List.of(candidate));
        when(jobMapper.countRunningByCourse(3L)).thenReturn(0L);
        when(jobMapper.claimJob(eq(11L), eq(1), eq("worker-1"), anyString(), eq(NOW), any()))
                .thenReturn(1);

        List<IndexJobClaimService.ClaimedJob> claimed = service.claimAvailable("worker-1", 1);

        assertEquals(1, claimed.size());
        verify(stateMapper).markVersionIndexing(7L, "worker-1", NOW);
    }

    @Test
    void failedConditionalClaimDoesNotMarkVersionIndexing() {
        IndexJobMapper jobMapper = mock(IndexJobMapper.class);
        IndexStateMapper stateMapper = mock(IndexStateMapper.class);
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        IndexJobClaimService service = new IndexJobClaimService(
                jobMapper, stateMapper, new IndexingProperties(), clock, transactionManager());
        IndexJob candidate = job(12L, 4L, 8L, 2);

        when(jobMapper.countRunningGlobal()).thenReturn(0L);
        when(jobMapper.selectClaimCandidates(NOW, 100)).thenReturn(List.of(candidate));
        when(jobMapper.countRunningByCourse(4L)).thenReturn(0L);
        when(jobMapper.claimJob(eq(12L), eq(2), eq("worker-1"), anyString(), eq(NOW), any()))
                .thenReturn(0);

        List<IndexJobClaimService.ClaimedJob> claimed = service.claimAvailable("worker-1", 1);

        assertEquals(0, claimed.size());
        verify(stateMapper, never()).markVersionIndexing(anyLong(), anyString(), any());
    }

    @Test
    void expiredLeaseReclaimRestoresVersionToPending() {
        IndexJobMapper jobMapper = mock(IndexJobMapper.class);
        IndexStateMapper stateMapper = mock(IndexStateMapper.class);
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        IndexJobClaimService service = new IndexJobClaimService(
                jobMapper, stateMapper, new IndexingProperties(), clock, transactionManager());
        IndexJob expired = job(13L, 5L, 9L, 4);

        when(jobMapper.selectExpiredRunning(NOW, 50)).thenReturn(List.of(expired));
        when(jobMapper.reclaimExpiredLease(13L, NOW, "index-reclaimer")).thenReturn(1);

        assertEquals(1, service.reclaimExpired());
        verify(stateMapper).markVersionPending(9L, "index-reclaimer", NOW);
    }

    @Test
    void expiredLeaseReclaimDoesNotTouchVersionWhenConditionalUpdateLoses() {
        IndexJobMapper jobMapper = mock(IndexJobMapper.class);
        IndexStateMapper stateMapper = mock(IndexStateMapper.class);
        Clock clock = Clock.fixed(NOW.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        IndexJobClaimService service = new IndexJobClaimService(
                jobMapper, stateMapper, new IndexingProperties(), clock, transactionManager());
        IndexJob expired = job(14L, 6L, 10L, 4);

        when(jobMapper.selectExpiredRunning(NOW, 50)).thenReturn(List.of(expired));
        when(jobMapper.reclaimExpiredLease(14L, NOW, "index-reclaimer")).thenReturn(0);

        assertEquals(0, service.reclaimExpired());
        verify(stateMapper, never()).markVersionPending(anyLong(), anyString(), any());
    }

    private static PlatformTransactionManager transactionManager() {
        PlatformTransactionManager txManager = mock(PlatformTransactionManager.class);
        try {
            when(txManager.getTransaction(any(TransactionDefinition.class)))
                    .thenAnswer(invocation -> new SimpleTransactionStatus());
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
        return txManager;
    }

    private static IndexJob job(Long id, Long courseId, Long versionId, int version) {
        IndexJob job = new IndexJob();
        job.setId(id);
        job.setCourseId(courseId);
        job.setVersionId(versionId);
        job.setVersion(version);
        job.setStatus("PENDING");
        return job;
    }
}
