package cn.learnloop.system.agent.plan;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

public interface IStudyPlanAgentService {
    record GenerateBO(@NotNull @AssertTrue Boolean authorized,
                      @NotBlank @Size(max = 200) String goal,
                      @NotNull @Min(1) @Max(1440) Integer dailyBudgetMinutes) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record MistakeRef(@NotNull @Positive Long id, @NotNull @Min(1) Integer version) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record AdjustBO(@NotNull @AssertTrue Boolean authorized,
                    @NotNull @Min(1) Integer planVersion,
                    @Size(max = 50) List<@NotNull @Valid MistakeRef> mistakes) {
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
