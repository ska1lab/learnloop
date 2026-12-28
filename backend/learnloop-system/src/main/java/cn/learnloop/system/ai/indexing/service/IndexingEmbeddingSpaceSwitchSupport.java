package cn.learnloop.system.ai.indexing.service;

import cn.learnloop.system.ai.indexing.domain.entity.RagCourseIndexState;
import cn.learnloop.system.ai.indexing.domain.entity.RagCourseRebuildTarget;
import cn.learnloop.system.ai.indexing.domain.vo.IndexVersionKey;
import cn.learnloop.system.ai.indexing.mapper.IndexJobMapper;
import cn.learnloop.system.ai.indexing.mapper.IndexStateMapper;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.service.model.EmbeddingSpaceSwitchContext;
import cn.learnloop.system.ai.service.model.EmbeddingSpaceSwitchSupport;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.mapper.CourseMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 向量空间语义切换适配（E02 激活事务内调用）：暂停受影响课程、创建新空间重建目标、
 * 将对应当前版本置为 PENDING，并取消绑定旧空间的活动任务；不自动入队重建（须教师手动触发）。
 * <p>任何异常向上抛出使 E02 启用事务整体回滚。</p>
 */
@Component
@RequiredArgsConstructor
public class IndexingEmbeddingSpaceSwitchSupport implements EmbeddingSpaceSwitchSupport {

    private static final String ACTOR = "index-space-switch";

    private final IndexStateMapper stateMapper;
    private final IndexJobMapper jobMapper;
    private final CourseMapper courseMapper;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final Clock clock;

    @Override
    public void prepareSwitch(EmbeddingSpaceSwitchContext context) {
        if (context == null || context.actorUserId() == null) {
            throw new IllegalStateException("missing embedding space switch context");
        }
        Long previousSpaceId = context.previousSpaceId();
        Long nextSpaceId = context.nextSpaceId();
        Long actorUserId = context.actorUserId();
        String actor = String.valueOf(actorUserId);
        Map<Long, Set<IndexVersionKey>> versionsByCourse = new LinkedHashMap<>();
        List<IndexVersionKey> searchable = stateMapper.selectSearchableCurrentVersionsBySpace(previousSpaceId);
        if (searchable != null) {
            for (IndexVersionKey key : searchable) {
                if (key != null && key.getCourseId() != null) {
                    versionsByCourse.computeIfAbsent(key.getCourseId(), k -> new LinkedHashSet<>()).add(key);
                }
            }
        }
        List<RagCourseRebuildTarget> unresolved = stateMapper.selectUnresolvedTargetsForPausedCourses();
        if (unresolved != null) {
            for (RagCourseRebuildTarget target : unresolved) {
                if (target != null && target.getCourseId() != null) {
                    IndexVersionKey key = new IndexVersionKey(
                            target.getCourseId(), target.getMaterialId(), target.getVersionId());
                    versionsByCourse.computeIfAbsent(target.getCourseId(), k -> new LinkedHashSet<>()).add(key);
                }
            }
        }
        versionsByCourse.keySet().stream().sorted().forEach(courseId -> {
            LocalDateTime now = nowUtc();
            Course course = courseMapper.selectActiveByIdForUpdate(courseId);
            if (course == null) {
                return;
            }
            stateMapper.selectCourseStateForUpdate(courseId);
            stateMapper.upsertCoursePaused(courseId, nextSpaceId, actorUserId, actor, now);
            Set<IndexVersionKey> keys = versionsByCourse.get(courseId);
            if (keys != null) {
                for (IndexVersionKey key : keys) {
                    if (!isCurrentMaterialVersion(key)) {
                        continue;
                    }
                    stateMapper.upsertTargetResetPending(
                            courseId, nextSpaceId, key.getMaterialId(), key.getVersionId(), actor, now);
                    versionMapper.resetIndexForRestore(key.getVersionId(), actor, now);
                }
            }
            jobMapper.cancelActiveBySpaceMismatch(courseId, nextSpaceId,
                    "VECTOR_SPACE_SWITCHED", actor, now);
            stateMapper.resetIndexingVersionsByCourse(courseId, actor, now);
            stateMapper.resumeCourseIfResolved(courseId, actor, now);
        });
    }

    private boolean isCurrentMaterialVersion(IndexVersionKey key) {
        if (key.getCourseId() == null || key.getMaterialId() == null || key.getVersionId() == null) {
            return false;
        }
        CourseMaterial material = materialMapper.selectByIdAny(key.getMaterialId());
        if (material == null
                || !Objects.equals(material.getCourseId(), key.getCourseId())
                || Boolean.TRUE.equals(material.getDeleted())
                || material.getPurgedAt() != null
                || !Objects.equals(material.getCurrentVersionId(), key.getVersionId())) {
            return false;
        }
        CourseMaterialVersion version = versionMapper.selectById(key.getVersionId());
        return version != null
                && Objects.equals(version.getCourseId(), key.getCourseId())
                && Objects.equals(version.getMaterialId(), key.getMaterialId())
                && MaterialVersionState.CURRENT.name().equals(version.getState());
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
