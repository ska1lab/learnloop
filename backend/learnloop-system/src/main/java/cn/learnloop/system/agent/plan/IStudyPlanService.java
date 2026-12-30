package cn.learnloop.system.agent.plan;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.List;

public interface IStudyPlanService {
    record ItemInput(@Positive Long id, @NotBlank @Size(max = 10) String date,
                     @NotBlank @Size(max = 500) String content,
                     @NotNull @Min(1) @Max(1440) Integer estimatedMinutes,
                     @NotBlank @Pattern(regexp = "TASK|POINT") String type,
                     @Positive Long taskId, @Positive Long pointId) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record PlanInput(@NotBlank @Size(max = 200) String goal,
                     @NotNull @Min(1) @Max(1440) Integer dailyBudgetMinutes,
                     @Size(max = 50) List<@NotNull @Valid ItemInput> items) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record ItemBO(@NotBlank @Size(max = 10) String date, @NotBlank @Size(max = 500) String content,
                  @NotNull @Min(1) @Max(1440) Integer estimatedMinutes,
                  @NotBlank @Pattern(regexp = "TASK|POINT") String type,
                  @Positive Long taskId, @Positive Long pointId) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record PlanPatchBO(@NotNull @Min(1) Integer version, @Size(max = 200) String goal,
                       @Min(1) @Max(1440) Integer dailyBudgetMinutes) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }

        @AssertTrue(message = "请提供需要修改的目标或每日时长")
        public boolean hasPatch() {
            return goal != null || dailyBudgetMinutes != null;
        }
    }

    record CompleteBO(@NotNull Boolean completed, @NotNull @Min(1) Integer version) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }

        @AssertTrue(message = "仅支持标记完成")
        public boolean isCompletionTrue() {
            return Boolean.TRUE.equals(completed);
        }
    }

    record PlanItemVO(String id, String date, String content, int estimatedMinutes, String type,
                      String taskId, String pointId, boolean completed, String completedAt, int version,
                      boolean sourceAvailable) {
    }

    record DeadlineRiskVO(String kind, String itemId, String taskId, String title, String dueAt, String date) {
    }

    record DaySummaryVO(String date, int plannedMinutes, int budgetMinutes, int itemCount) {
    }

    record GapVO(List<String> unassignedRequiredTaskIds, int capacityShortfallMinutes,
                 List<DeadlineRiskVO> deadlineRisks, List<DaySummaryVO> days) {
    }

    record PlanVO(String id, String goal, int dailyBudgetMinutes, String startDate, String endDate,
                  String status, String source, int version, List<PlanItemVO> items, int completedCount,
                  int totalCount, Integer completionPercent, GapVO gaps, String createTime, String updateTime) {
    }

    record PlanDraftVO(String id, String scene, String status, boolean noAdjustment, String goal,
                       Integer dailyBudgetMinutes, String startDate, String endDate, List<PlanItemVO> items,
                       String reason, Object basis, Object diff, String expiresAt, boolean modified) {
    }

    record ShareVO(String planId, boolean shared) {
    }

    record ShareBO(@NotNull @Positive Long planId, @NotNull Boolean enabled) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record ListVO(boolean readOnly, PlanVO plan, PlanDraftVO pendingDraft, ShareVO share) {
    }

    ListVO get(PlanRequest request);

    PlanVO create(PlanRequest request, PlanInput body);

    PlanVO update(PlanRequest request, PlanPatchBO body);

    PlanItemVO addItem(PlanRequest request, ItemBO body);

    PlanItemVO updateItem(PlanRequest request, Long itemId, int version, ItemBO body);

    PlanItemVO completeItem(PlanRequest request, Long itemId, CompleteBO body);

    boolean deleteItem(PlanRequest request, Long itemId, int version);

    ShareVO updateShare(PlanRequest request, ShareBO body);
}
