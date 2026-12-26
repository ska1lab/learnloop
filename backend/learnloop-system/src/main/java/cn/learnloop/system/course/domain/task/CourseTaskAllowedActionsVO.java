package cn.learnloop.system.course.domain.task;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CourseTaskAllowedActionsVO {

    private boolean edit;

    private boolean publish;

    private boolean delete;

    /** 撤回已发布任务（仅进行中课程） */
    private boolean withdraw;

    /** 复制为新草稿（可写课程） */
    private boolean copy;

    /** 只读查看任务进度（已发布或已撤回任务） */
    private boolean progress;
}
