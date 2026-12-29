package cn.learnloop.system.agent.record;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.system.agent.mapper.RecordDraftMapper;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import java.time.*;
import java.util.Map;
import static cn.learnloop.common.exception.enums.AgentErrorCodeConstants.*;

@Component
@RequiredArgsConstructor
class RecordDecisions {
    private final Clock clock;
    private final RecordDraftMapper drafts;
    private final AuditLogService audit;

    void invalidate(RecordRequest r, Long id, String reason) {
        var pending = drafts.pending(r, id);
        if (pending != null) finish(r, pending, null, reason);
    }

    void finish(RecordRequest r, RecordDraft draft, String text, String reason) {
        var now = LocalDateTime.now(clock.withZone(ZoneOffset.UTC));
        var status = reason != null ? "INVALIDATED" : text == null ? "REJECTED" : "ACCEPTED";
        var event = switch (status) {
            case "ACCEPTED" -> AuditEventType.AGENT_DRAFT_CONFIRMED;
            case "REJECTED" -> AuditEventType.AGENT_DRAFT_REJECTED;
            default -> AuditEventType.AGENT_DRAFT_INVALIDATED;
        };
        if (drafts.decide(r, draft.id(), status, text, reason, now) != 1
                || text != null && drafts.attach(r, draft, now) != 1) {
            throw new ServiceException(AGENT_DRAFT_STATE_CONFLICT);
        }
        audit.recordInCurrentTx(event, r.userId(), null, r.actor().getSessionId(), r.actor().getClientType(),
                r.meta() == null ? null : r.meta().clientIp(), true, "SUCCESS",
                Map.of("courseId", r.courseId().toString(), "draftId", draft.id().toString(), "recordId", draft.recordId().toString(),
                        "decision", status, "modified", text != null && !text.equals(draft.originalText())));
    }
}
