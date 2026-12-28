package cn.learnloop.system.ai.indexing;

import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import cn.learnloop.system.ai.indexing.service.IndexCourseStateService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class IndexCourseStateServiceTest {

    @Test
    void reconcileResetsOrphanedIndexingVersionsAndResumesResolvedPausedCourses() {
        IndexStateMapper stateMapper = mock(IndexStateMapper.class);
        LocalDateTime now = LocalDateTime.of(2026, 2, 3, 4, 5, 6);
        Clock clock = Clock.fixed(now.toInstant(ZoneOffset.UTC), ZoneOffset.UTC);
        IndexCourseStateService service = new IndexCourseStateService(stateMapper, clock);

        service.reconcileCourseStates();

        verify(stateMapper).resetOrphanedIndexingVersions("index-reconciler", now);
        verify(stateMapper).resumeResolvedPausedCourses("index-reconciler", now);
    }
}
