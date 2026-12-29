package cn.learnloop.system.agent.plan;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record StudyPlanItem(Long id, Long courseId, Long planId, LocalDate itemDate, String content,
                            int estimatedMinutes, String itemType, Long taskId, Long pointId,
                            boolean completed, LocalDateTime completedAt, int version,
                            LocalDateTime createTime, LocalDateTime updateTime) {
}
