package cn.learnloop.system.ai.qa.domain.vo;

import lombok.Data;

@Data
public class QaQualityAggregateRow {

    private long participatingStudentCount;
    private long effectiveTurnCount;
    private long answeredCount;
    private long partiallyAnsweredCount;
    private long refusalCount;
    private long feedbackStudentCount;
    private long feedbackCount;
    private long helpfulCount;
    private long unhelpfulCount;
    private long reasonInaccurateCount;
    private long reasonIncompleteCount;
    private long reasonCitationMismatchCount;
    private long reasonLocationInaccurateCount;
    private long reasonMisunderstoodCount;
    private long reasonFalseRefusalCount;
    private long reasonOtherCount;
}
