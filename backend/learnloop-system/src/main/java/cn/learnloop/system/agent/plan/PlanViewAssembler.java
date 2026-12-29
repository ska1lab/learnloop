package cn.learnloop.system.agent.plan;

import cn.learnloop.system.agent.plan.IStudyPlanService.*;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.system.service.UtcTimeUtils;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class PlanViewAssembler {
    private final PlanPayloadCodec codec;

    public PlanItemVO itemVO(StudyPlanItem row, boolean sourceAvailable) {
        boolean available = sourceAvailable && ("TASK".equals(row.itemType())
                ? row.taskId() != null : "POINT".equals(row.itemType()) && row.pointId() != null);
        return new PlanItemVO(String.valueOf(row.id()), row.itemDate().toString(), row.content(),
                row.estimatedMinutes(), row.itemType(),
                row.taskId() == null ? null : String.valueOf(row.taskId()),
                row.pointId() == null ? null : String.valueOf(row.pointId()),
                row.completed(), UtcTimeUtils.formatUtc(row.completedAt()), row.version(), available);
    }

    public List<PlanItemVO> planItems(List<StudyPlanItem> rows, Map<Long, PlanFacts.TaskFact> tasks,
                                      Map<Long, KnowledgePoint> points) {
        List<PlanItemVO> result = new ArrayList<>();
        for (StudyPlanItem row : rows) {
            boolean available = "TASK".equals(row.itemType())
                    ? tasks.containsKey(row.taskId())
                    : "POINT".equals(row.itemType()) && points.containsKey(row.pointId());
            result.add(itemVO(row, available));
        }
        return result;
    }

    public PlanVO planVO(StudyPlan plan, List<StudyPlanItem> rows, StudyPlanRules.GapSummary gaps,
                         Map<Long, PlanFacts.TaskFact> tasks, Map<Long, KnowledgePoint> points) {
        List<PlanItemVO> items = planItems(rows, tasks, points);
        int completed = (int) rows.stream().filter(StudyPlanItem::completed).count();
        int total = rows.size();
        Integer percent = total == 0 ? null : (int) Math.round(completed * 100.0 / total);
        return new PlanVO(String.valueOf(plan.id()), plan.goal(), plan.dailyBudgetMinutes(),
                plan.startDate().toString(), plan.endDate().toString(), plan.status(), plan.source(),
                plan.version(), items, completed, total, percent, gapVO(gaps),
                UtcTimeUtils.formatUtc(plan.createTime()), UtcTimeUtils.formatUtc(plan.updateTime()));
    }

    public GapVO gapVO(StudyPlanRules.GapSummary gaps) {
        if (gaps == null) {
            return null;
        }
        List<String> unassigned = gaps.unassignedRequiredTaskIds().stream().map(String::valueOf).toList();
        List<DeadlineRiskVO> risks = gaps.deadlineRisks().stream()
                .map(r -> new DeadlineRiskVO(r.kind(),
                        r.itemId() == null ? null : r.itemId().toString(),
                        r.taskId() == null ? null : r.taskId().toString(),
                        r.title(), UtcTimeUtils.formatUtc(r.dueAt()), r.date().toString()))
                .toList();
        List<DaySummaryVO> days = gaps.days().stream()
                .map(d -> new DaySummaryVO(d.date().toString(), d.plannedMinutes(), d.budgetMinutes(), d.itemCount()))
                .toList();
        return new GapVO(unassigned, gaps.capacityShortfallMinutes(), risks, days);
    }

    public List<PlanItemVO> draftItems(PlanPayloadCodec.Payload payload) {
        return draftItems(payload, null, null);
    }

    public List<PlanItemVO> draftItems(PlanPayloadCodec.Payload payload,
                                       Map<Long, PlanFacts.TaskFact> tasks,
                                       Map<Long, KnowledgePoint> points) {
        if (payload == null || payload.items() == null) {
            return List.of();
        }
        List<PlanItemVO> result = new ArrayList<>();
        for (PlanPayloadCodec.PayloadItem item : payload.items()) {
            boolean available = true;
            if (tasks != null && points != null) {
                available = "TASK".equals(item.type())
                        ? item.taskId() != null && tasks.containsKey(item.taskId())
                        : "POINT".equals(item.type()) && item.pointId() != null && points.containsKey(item.pointId());
            }
            result.add(new PlanItemVO(
                    item.id() == null ? null : item.id().toString(),
                    item.date() == null ? null : item.date().toString(),
                    item.content(), item.estimatedMinutes(), item.type(),
                    item.taskId() == null ? null : item.taskId().toString(),
                    item.pointId() == null ? null : item.pointId().toString(),
                    item.completed(),
                    item.completedAt() == null ? null : UtcTimeUtils.formatUtc(item.completedAt()),
                    item.version() == null ? 0 : item.version(), available));
        }
        return result;
    }

    public PlanDraftVO draftVO(PlanDraft draft) {
        return draftVO(draft, null, null);
    }

    public PlanDraftVO draftVO(PlanDraft draft, Map<Long, PlanFacts.TaskFact> tasks,
                               Map<Long, KnowledgePoint> points) {
        var payload = codec.decode(draft.planPayload());
        return new PlanDraftVO(String.valueOf(draft.id()), draft.scene(), draft.status(),
                payload != null && payload.noAdjustment(),
                payload == null ? null : payload.goal(),
                payload == null ? null : payload.dailyBudgetMinutes(),
                payload == null || payload.startDate() == null ? null : payload.startDate().toString(),
                payload == null || payload.endDate() == null ? null : payload.endDate().toString(),
                draftItems(payload, tasks, points), draft.planReason(),
                codec.parseJson(draft.planBasis()), codec.parseJson(draft.planDiff()),
                UtcTimeUtils.formatUtc(draft.expiresAt()), draft.modified());
    }
}
