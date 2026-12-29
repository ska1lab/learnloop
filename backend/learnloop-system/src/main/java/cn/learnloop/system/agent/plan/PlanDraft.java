package cn.learnloop.system.agent.plan;

import java.time.LocalDateTime;

public record PlanDraft(Long id, Long courseId, Long createdBy, String memberRole, LocalDateTime memberJoinedAt,
                        String scene, Long runId, Long planId, Integer planVersion, String planPayload,
                        String finalPlanPayload, String planReason, String planBasis, String planDiff,
                        Long appliedPlanId, String status, boolean modified, LocalDateTime expiresAt,
                        LocalDateTime decidedAt, String invalidatedReason, LocalDateTime createTime) {
}
