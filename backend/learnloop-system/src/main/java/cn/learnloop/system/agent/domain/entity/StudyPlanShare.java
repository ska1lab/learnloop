package cn.learnloop.system.agent.domain.entity;

import java.time.LocalDateTime;

/**
 * 当前学习计划进展共享许可（{@code study_plan_share}）。
 */
public record StudyPlanShare(Long id,
                             Long courseId,
                             Long planId,
                             Long studentId,
                             LocalDateTime memberJoinedAt,
                             boolean shared,
                             LocalDateTime sharedAt,
                             LocalDateTime revokedAt,
                             int version,
                             LocalDateTime createTime,
                             LocalDateTime updateTime) {
}
