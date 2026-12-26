package cn.learnloop.system.course.service.task;

import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.entity.CourseTask;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.CourseTaskRequirement;
import cn.learnloop.system.course.domain.enums.TaskAssignmentSource;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.mapper.CourseTaskAssignmentMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.TreeSet;

/**
 * 教学任务个人分配统一补齐实现（遵循 ADR-0005 按取得资格的真实时点确定个人必做范围）。
 * <p>冲突时保留原有分配与历史记录；绝不因账号启用而恢复已被移除的学生。</p>
 */
@Service
@RequiredArgsConstructor
public class CourseTaskAssignmentServiceImpl implements ICourseTaskAssignmentService {

    private final CourseTaskAssignmentMapper assignmentMapper;
    private final CourseMapper courseMapper;
    private final CourseMemberMapper courseMemberMapper;

    @Override
    public int backfillMissingForStudentInTx(Course course,
                                             Long studentId,
                                             LocalDateTime effectiveAtUtc,
                                             TaskAssignmentSource source) {
        if (studentId == null) {
            return 0;
        }
        return backfillMissingForStudentsInTx(course, List.of(studentId), effectiveAtUtc, source);
    }

    @Override
    public int backfillMissingForStudentsInTx(Course course,
                                              Collection<Long> studentIds,
                                              LocalDateTime effectiveAtUtc,
                                              TaskAssignmentSource source) {
        if (course == null
                || !CourseStatus.ONGOING.name().equals(course.getStatus())
                || studentIds == null
                || studentIds.isEmpty()
                || effectiveAtUtc == null
                || source == null) {
            return 0;
        }
        List<CourseTask> publishedTasks = assignmentMapper.selectPublishedTasksByCourse(course.getId());
        if (publishedTasks == null || publishedTasks.isEmpty()) {
            return 0;
        }

        int inserted = 0;
        TreeSet<Long> sortedStudents = new TreeSet<>();
        for (Long sid : studentIds) {
            if (sid != null) {
                sortedStudents.add(sid);
            }
        }
        for (CourseTask task : publishedTasks) {
            boolean isRequired = CourseTaskRequirement.REQUIRED.name().equals(task.getRequirement());
            boolean requiredForStudent = isRequired && !CourseTaskRules.isPastDue(task.getDueAt(), effectiveAtUtc);
            for (Long studentId : sortedStudents) {
                inserted += assignmentMapper.insertMissingAssignmentIgnoreConflict(
                        course.getId(),
                        task.getId(),
                        studentId,
                        effectiveAtUtc,
                        source.name(),
                        requiredForStudent,
                        task.getDueAt()
                );
            }
        }
        return inserted;
    }

    @Override
    public void backfillOnStudentAccountEnabledInTx(Long studentId, LocalDateTime enabledAtUtc) {
        if (studentId == null || enabledAtUtc == null) {
            return;
        }
        // 调用方已持有 sys_user(studentId) 行锁；严格按 course_id 升序锁定课程，再复核成员状态，避免死锁与竞态误配。
        List<Long> candidateCourseIds = assignmentMapper.selectOngoingCourseIdsForActiveStudent(studentId);
        if (candidateCourseIds == null || candidateCourseIds.isEmpty()) {
            return;
        }
        TreeSet<Long> sortedCourseIds = new TreeSet<>(candidateCourseIds);
        assignmentMapper.lockCoursesByIdsAscending(sortedCourseIds);

        for (Long courseId : sortedCourseIds) {
            Course freshCourse = courseMapper.selectActiveById(courseId);
            if (freshCourse == null || !CourseStatus.ONGOING.name().equals(freshCourse.getStatus())) {
                continue;
            }
            CourseMember freshMember = courseMemberMapper.selectMemberForUpdate(courseId, studentId);
            if (freshMember == null
                    || !CourseMemberRole.STUDENT.name().equals(freshMember.getMemberRole())
                    || !CourseMemberStatus.ACTIVE.name().equals(freshMember.getMemberStatus())) {
                continue;
            }
            backfillMissingForStudentInTx(freshCourse, studentId, enabledAtUtc, TaskAssignmentSource.ACCOUNT_ENABLE);
        }
    }
}
