package cn.learnloop.system.course.service.task;

import cn.learnloop.system.system.service.user.StudentAccountEnabledHook;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * M1 账号启用扩展实现：学生账号启用时按真实启用 UTC 时点补齐所在进行中课程的缺失任务分配。
 */
@Component
@RequiredArgsConstructor
public class TaskStudentAccountEnabledHook implements StudentAccountEnabledHook {

    private final ICourseTaskAssignmentService taskAssignmentService;

    @Override
    public void onStudentEnabledInTx(Long studentId, LocalDateTime enabledAtUtc) {
        taskAssignmentService.backfillOnStudentAccountEnabledInTx(studentId, enabledAtUtc);
    }
}
