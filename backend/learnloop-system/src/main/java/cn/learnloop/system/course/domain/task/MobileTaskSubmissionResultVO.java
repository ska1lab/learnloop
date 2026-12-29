package cn.learnloop.system.course.domain.task;

import lombok.Data;

/**
 * 学生提交成功后的本人作答与完成进度结果。
 */
@Data
public class MobileTaskSubmissionResultVO {

    private MobileTaskSubmissionVO submission;
    private boolean completed;
    private String completedAt;
    private String progressState;
    private boolean overdue;
    private int progressVersion;
    private boolean viewed;
    private boolean canComplete;
    private boolean canSubmit;
    private boolean readOnly;
}
