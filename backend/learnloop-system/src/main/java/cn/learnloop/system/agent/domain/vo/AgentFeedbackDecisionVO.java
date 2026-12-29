package cn.learnloop.system.agent.domain.vo;

import cn.learnloop.system.course.domain.task.CourseTaskEvaluationVO;
import lombok.Data;

/**
 * 单份反馈草案确认或拒绝结果。
 */
@Data
public class AgentFeedbackDecisionVO {

    private String draftId;
    private String status;
    private Boolean modified;
    private String decidedAt;
    private String evaluationId;
    private String submissionId;
    private CourseTaskEvaluationVO evaluation;
}
