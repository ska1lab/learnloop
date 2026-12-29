package cn.learnloop.system.agent.plan;

import cn.learnloop.system.agent.mapper.PlanDraftMapper;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class PlanDraftDecisions {
    private final PlanDraftMapper drafts;
    private final AuditLogService audit;
    private final Clock clock;

    LocalDateTime now() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
    }

    public void invalidatePending(PlanRequest r, String reason) {
        LocalDateTime now = now();
        for (PlanDraft draft : drafts.selectPendingForUpdate(r)) {
            if (drafts.invalidate(r, draft.id(), reason, now) == 1) {
                record(r, AuditEventType.AGENT_DRAFT_INVALIDATED, draft, "INVALIDATED",
                        draft.modified(), draft.appliedPlanId(), draft.planVersion(), reason);
            }
        }
    }

    void record(PlanRequest r, AuditEventType event, PlanDraft draft, String decision, boolean modified,
                Long planId, Integer planVersion, String invalidatedReason) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(r.courseId()));
        detail.put("draftId", String.valueOf(draft.id()));
        if (draft.runId() != null) {
            detail.put("runId", String.valueOf(draft.runId()));
        }
        detail.put("scene", draft.scene());
        detail.put("draftStatus", decision);
        detail.put("decision", decision);
        detail.put("modified", modified);
        Long shownPlanId = planId != null ? planId : draft.planId();
        if (shownPlanId != null) {
            detail.put("planId", String.valueOf(shownPlanId));
        }
        if (planVersion != null) {
            detail.put("planVersion", planVersion);
        }
        if (invalidatedReason != null) {
            detail.put("invalidatedReason", invalidatedReason);
        }
        audit.recordInCurrentTx(event, r.userId(), null, r.actor().getSessionId(), r.actor().getClientType(),
                r.meta() == null ? null : r.meta().clientIp(), true, "SUCCESS", detail);
    }
}
