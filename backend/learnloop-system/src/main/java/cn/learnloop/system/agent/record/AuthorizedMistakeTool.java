package cn.learnloop.system.agent.record;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.system.agent.config.AgentProperties;
import cn.learnloop.system.agent.service.AgentCourseSwitchService;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import java.time.*;
import java.util.Map;
import java.util.Objects;
import static cn.learnloop.common.exception.enums.AgentErrorCodeConstants.AGENT_DISABLED;

/** Only the adjustment request handler binds a selection. The model receives read(id) alone. */
@Service
@RequiredArgsConstructor
public class AuthorizedMistakeTool {
    private final RecordAccess access;
    private final AgentCourseSwitchService courseSwitch;
    private final AgentProperties properties;
    private final AuditLogService audit;
    private final Clock clock;

    public record Mistake(String title, String question, String wrongAnswer, String personalAnalysis) {}

    public Selection authorize(RecordRequest request, Map<Long,Integer> selectedVersions) {
        var selected = Map.copyOf(selectedVersions);
        return access.inCourse(request, true, true, ctx -> {
            if (!courseSwitch.isEnabled(request.courseId())) throw new ServiceException(AGENT_DISABLED);
            selected.forEach((id, version) -> requireMistake(request, id, version));
            return new Selection(request, selected, ctx.member().getJoinedAt());
        });
    }

    private LearningRecord requireMistake(RecordRequest r, Long id, Integer version) {
        var row = access.owned(r, id);
        if (!"MISTAKE".equals(row.type()) || !row.version().equals(version)) {
            throw access.denied(r, CourseAccessService.REASON_RESOURCE_MISMATCH);
        }
        return row;
    }

    public final class Selection implements AutoCloseable {
        private final RecordRequest request;
        private final Long userId;
        private final Long sessionId;
        private final Map<Long,Integer> selected;
        private final LocalDateTime joined;
        private final Instant expires = clock.instant().plus(properties.getRunTimeout());
        private boolean closed;

        private Selection(RecordRequest request, Map<Long,Integer> selected, LocalDateTime joined) {
            this.request = request;
            this.userId = request.userId();
            this.sessionId = request.actor().getSessionId();
            this.selected = selected;
            this.joined = joined;
        }

        public synchronized Mistake read(Long id) {
            return access.inCourse(request, true, true, ctx -> {
                if (closed || id == null || !selected.containsKey(id) || !clock.instant().isBefore(expires)
                        || !userId.equals(request.userId()) || !sessionId.equals(request.actor().getSessionId())
                        || !Objects.equals(joined, ctx.member().getJoinedAt())) {
                    throw access.denied(request, CourseAccessService.REASON_RESOURCE_MISMATCH);
                }
                if (!courseSwitch.isEnabled(request.courseId())) throw new ServiceException(AGENT_DISABLED);
                var row = requireMistake(request, id, selected.get(id));
                audit.recordInCurrentTx(AuditEventType.AGENT_MISTAKE_READ, userId, null, sessionId,
                        request.actor().getClientType(), null, true, "SUCCESS",
                        Map.of("courseId", request.courseId().toString(), "tool", "AUTHORIZED_MISTAKE", "resultCount", 1));
                return new Mistake(row.title(), row.body(), row.wrongAnswer(), row.analysis());
            });
        }

        public synchronized void close() { closed = true; }
    }
}
