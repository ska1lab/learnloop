package cn.learnloop.system.ai.indexing.service;

import cn.learnloop.system.ai.indexing.domain.entity.RagCourseIndexState;
import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;

/**
 * 课程索引状态与重建目标的同事务辅助操作（暂停/恢复、目标成功/失败），不打开新事务。
 */
@Service
@RequiredArgsConstructor
public class IndexCourseStateService {

    public static final String RECONCILER_ACTOR = "index-reconciler";

    private final IndexStateMapper stateMapper;
    private final Clock clock;

    /**
     * 周期校正：将无运行中任务的遗留 INDEXING 版本恢复为 PENDING，并恢复已无有效未解决目标的暂停课程。
     */
    public void reconcileCourseStates() {
        LocalDateTime now = nowUtc();
        stateMapper.resetOrphanedIndexingVersions(RECONCILER_ACTOR, now);
        stateMapper.resumeResolvedPausedCourses(RECONCILER_ACTOR, now);
    }

    public RagCourseIndexState state(Long courseId) {
        return stateMapper.selectCourseState(courseId);
    }

    public void markTargetReadyInTx(Long courseId, Long spaceId, Long versionId, String actor) {
        stateMapper.markTargetReady(courseId, spaceId, versionId, actor, nowUtc());
    }

    public void markTargetFailedInTx(Long courseId, Long spaceId, Long versionId,
                                     String failureCode, String failureReason, String actor) {
        stateMapper.markTargetFailed(courseId, spaceId, versionId, failureCode, failureReason, actor, nowUtc());
    }

    public boolean resumeIfResolvedInTx(Long courseId, String actor) {
        return stateMapper.resumeCourseIfResolved(courseId, actor, nowUtc()) == 1;
    }

    public LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
