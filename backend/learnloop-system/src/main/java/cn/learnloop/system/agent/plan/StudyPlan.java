package cn.learnloop.system.agent.plan;

import java.time.LocalDate;
import java.time.LocalDateTime;

public record StudyPlan(Long id, Long courseId, Long studentId, String goal, int dailyBudgetMinutes,
                        LocalDate startDate, LocalDate endDate, String status, String source, int version,
                        LocalDateTime createTime, LocalDateTime updateTime) {
}
