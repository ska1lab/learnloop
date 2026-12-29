package cn.learnloop.system.agent.domain.vo;

import cn.learnloop.system.course.domain.task.CourseTaskDetailVO;
import lombok.Data;

/**
 * 草案确认或拒绝结果。
 */
@Data
public class AgentDraftDecisionVO {

    private String draftId;

    private String status;

    private Boolean modified;

    private String taskId;

    private String decidedAt;

    private CourseTaskDetailVO task;
}
