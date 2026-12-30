package cn.learnloop.system.agent.summary;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public interface IClassSummaryAgentService {

    record ConfirmBO(@NotBlank @Size(max = 5000) String summary) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record ClassSummaryLatestVO(String draftId, String summary, boolean modified, String decidedAt,
                                String asOf, String metricVersion, String source) {
    }

    record ClassSummaryDraftVO(String id, String courseId, String scene, String status,
                               String originalSummary, String finalSummary, boolean modified,
                               String asOf, String metricVersion, String source,
                               Object basis, String expiresAt, String createTime,
                               String decidedAt, String invalidatedReason,
                               String audience, String impact) {
    }

    record ClassSummaryStateVO(ClassSummaryLatestVO latest, ClassSummaryDraftVO pendingDraft) {
    }

    record ClassSummaryDecisionVO(String draftId, String status, boolean modified,
                                  String decidedAt, String summary) {
    }

    ClassSummaryDraftVO generate(SummaryRequest request);

    ClassSummaryStateVO state(SummaryRequest request);

    ClassSummaryDecisionVO confirm(SummaryRequest request, Long draftId, ConfirmBO body);

    ClassSummaryDecisionVO reject(SummaryRequest request, Long draftId);

    ClassSummaryDraftVO regenerate(SummaryRequest request, Long draftId);
}
