package cn.learnloop.system.agent.plan;

import java.time.LocalDateTime;

public final class PlanFacts {
    private PlanFacts() {
    }

    public record TaskFact(Long id, String title, String status, LocalDateTime dueAt,
                           LocalDateTime assignedDueAt, String requirement,
                           String completionMode, Boolean completed, Integer progressVersion,
                           Boolean submitted, Boolean requiredForStudent, Integer estimatedMinutes,
                           Integer taskVersion) {
    }

    public record EvaluationFact(Long id, Long taskId, String taskTitle, Integer score, String feedback,
                                 Integer version, LocalDateTime updatedAt) {
    }

    public record MistakeFact(Long id, String type, String title, Integer version) {
    }
}
