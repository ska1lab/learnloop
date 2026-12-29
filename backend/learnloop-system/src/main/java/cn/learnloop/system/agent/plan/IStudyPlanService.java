package cn.learnloop.system.agent.plan;

import com.fasterxml.jackson.annotation.JsonAnySetter;

import java.util.List;

public interface IStudyPlanService {
    record ItemInput(Long id, String date, String content, Integer estimatedMinutes, String type,
                     Long taskId, Long pointId) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record PlanInput(String goal, Integer dailyBudgetMinutes, List<ItemInput> items) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record ItemBO(String date, String content, Integer estimatedMinutes, String type, Long taskId, Long pointId) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record PlanPatchBO(Integer version, String goal, Integer dailyBudgetMinutes) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
        }
    }

    record CompleteBO(Boolean completed, Integer version) {
        @JsonAnySetter
        public void unknown(String key, Object value) {
            throw new IllegalArgumentException("未知字段");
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

    record ListVO(boolean readOnly, PlanVO plan, PlanDraftVO pendingDraft) {
    }

    ListVO get(PlanRequest request);

    PlanVO create(PlanRequest request, PlanInput body);

    PlanVO update(PlanRequest request, PlanPatchBO body);

    PlanItemVO addItem(PlanRequest request, ItemBO body);

    PlanItemVO updateItem(PlanRequest request, Long itemId, int version, ItemBO body);

    PlanItemVO completeItem(PlanRequest request, Long itemId, CompleteBO body);

    boolean deleteItem(PlanRequest request, Long itemId, int version);
}
