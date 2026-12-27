package cn.learnloop.system.ai.material.service;

import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.mapper.RagIndexJobMapper;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.service.lifecycle.CourseArchiveHook;
import lombok.RequiredArgsConstructor;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * 课程归档钩子：在同一归档事务内取消候选版本索引任务并使候选版本失效，不改当前版本、可见性与原件；
 * 归档只读保留，后续恢复课程不会复活已失效候选。
 */
@Component
@Order(40)
@RequiredArgsConstructor
public class MaterialArchiveHook implements CourseArchiveHook {

    private final CourseMaterialVersionMapper versionMapper;
    private final RagIndexJobMapper ragIndexJobMapper;

    @Override
    public void onCourseArchivedInTx(Course course, Long actorUserId, String operationId, LocalDateTime archivedAt) {
        String actorKey = actorUserId == null ? "" : String.valueOf(actorUserId);
        ragIndexJobMapper.cancelActiveCandidateByCourse(course.getId(), "COURSE_ARCHIVED", actorKey, archivedAt);
        versionMapper.invalidateCandidatesByCourse(course.getId(), actorKey, archivedAt);
    }
}
