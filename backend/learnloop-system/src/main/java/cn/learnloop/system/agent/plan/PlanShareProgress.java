package cn.learnloop.system.agent.plan;

/**
 * 教师学情列表可读取的获准计划进度聚合（仅完成数、总数，不含任何计划明细）。
 */
public record PlanShareProgress(Long studentId, Long planId, int completedCount, int totalCount) {
}
