package cn.learnloop.system.course.domain.task;

import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Mobile 学生端任务完成/撤销与个人进度状态。
 */
@Data
@NoArgsConstructor
public class MobileTaskProgressVO {

    private boolean completed;

    private String completedAt;

    private String progressState;

    private boolean overdue;

    private int progressVersion;

    private boolean viewed;

    private String completionMode;

    private boolean canComplete;

    private boolean canSubmit;

    private boolean readOnly;
}
