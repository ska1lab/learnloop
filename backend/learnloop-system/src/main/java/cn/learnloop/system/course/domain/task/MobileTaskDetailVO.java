package cn.learnloop.system.course.domain.task;

import lombok.Data;
import lombok.EqualsAndHashCode;
import lombok.NoArgsConstructor;

import java.util.ArrayList;
import java.util.List;

/**
 * Mobile 学生端任务详情（只读视图，不含查看写入）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@NoArgsConstructor
public class MobileTaskDetailVO extends MobileTaskSummaryVO {

    private String instructions;

    private String learningObjective;

    private Integer estimatedMinutes;

    private List<MobileTaskKnowledgeRefVO> knowledgePoints = new ArrayList<>();

    private MobileTaskSubmissionVO submission;

    private MobileTaskEvaluationVO evaluation;
}
