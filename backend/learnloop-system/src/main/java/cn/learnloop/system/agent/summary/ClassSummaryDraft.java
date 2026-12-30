package cn.learnloop.system.agent.summary;

import java.time.LocalDateTime;

public record ClassSummaryDraft(Long id,
                                Long courseId,
                                Long createdBy,
                                String memberRole,
                                LocalDateTime memberJoinedAt,
                                String scene,
                                Long runId,
                                String originalSummary,
                                String finalSummary,
                                String summaryBasis,
                                boolean modified,
                                String status,
                                LocalDateTime expiresAt,
                                Long decidedBy,
                                LocalDateTime decidedAt,
                                String invalidatedReason,
                                int version,
                                LocalDateTime createTime,
                                LocalDateTime updateTime) {
}
