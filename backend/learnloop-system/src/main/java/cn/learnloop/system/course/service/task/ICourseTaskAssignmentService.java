package cn.learnloop.system.course.service.task;

import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.TaskAssignmentSource;

import java.time.LocalDateTime;
import java.util.Collection;

/**
 * 教学任务个人分配补齐服务（统一封装五个入口的缺失分配补齐与冲突保留语义）。
 */
public interface ICourseTaskAssignmentService {

    int backfillMissingForStudentInTx(Course course,
                                      Long studentId,
                                      LocalDateTime effectiveAtUtc,
                                      TaskAssignmentSource source);

    int backfillMissingForStudentsInTx(Course course,
                                       Collection<Long> studentIds,
                                       LocalDateTime effectiveAtUtc,
                                       TaskAssignmentSource source);

    void backfillOnStudentAccountEnabledInTx(Long studentId, LocalDateTime enabledAtUtc);
}
