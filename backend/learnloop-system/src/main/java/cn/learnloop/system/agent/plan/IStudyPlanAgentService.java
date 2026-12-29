package cn.learnloop.system.agent.plan;

import com.fasterxml.jackson.annotation.JsonAnySetter;

import java.util.List;

public interface IStudyPlanAgentService {
    record GenerateBO(Boolean authorized, String goal, Integer dailyBudgetMinutes) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record MistakeRef(Long id, Integer version) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record AdjustBO(Boolean authorized, Integer planVersion, List<MistakeRef> mistakes) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record PlanDecisionVO(String draftId, String status, boolean modified, String planId,
                          Integer planVersion, String decidedAt) {
    }

    IStudyPlanService.PlanDraftVO generate(PlanRequest request, GenerateBO body);

    IStudyPlanService.PlanDraftVO adjust(PlanRequest request, AdjustBO body);

    PlanDecisionVO confirm(PlanRequest request, Long draftId, IStudyPlanService.PlanInput body);

    PlanDecisionVO reject(PlanRequest request, Long draftId);

    IStudyPlanService.PlanDraftVO regenerate(PlanRequest request, Long draftId);
}
