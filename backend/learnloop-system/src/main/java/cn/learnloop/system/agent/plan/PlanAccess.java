package cn.learnloop.system.agent.plan;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.system.agent.service.AgentAccessGuard;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.domain.enums.ClientType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.function.Function;
import static cn.learnloop.common.exception.enums.GlobalErrorCodeConstants.FORBIDDEN;

@Component
@RequiredArgsConstructor
public class PlanAccess {
    static final String MANAGE = "course:plan:manage";
    static final String GENERATE = "course:agent:plan:generate";
    private final CourseAccessService access;
    private final PlatformTransactionManager transactions;
    private final AgentAccessGuard guard;

    <T> T inCourse(PlanRequest r, boolean write, boolean ai, Function<CourseAccessContext, T> action) {
        var allowed = write ? Set.of(CourseStatus.ONGOING) : Set.of(CourseStatus.ONGOING, CourseStatus.ARCHIVED);
        var requirement = new CourseAccessRequirement(CourseMemberRole.STUDENT, false, allowed, "STUDY_PLAN");
        try {
            return new TransactionTemplate(transactions).execute(tx -> {
                var context = access.lockAndRequireAccessInTx(r.actor(), r.courseId(), requirement, MANAGE, r.meta(), r.path());
                if (!ClientType.MOBILE.getCode().equals(r.actor().getClientType())
                        || !guard.isSessionActive(r.actor().getSessionId(), r.userId(), ClientType.MOBILE)
                        || ai && !guard.hasPermission(r.userId(), GENERATE)) {
                    throw denied(r, CourseAccessService.REASON_PERMISSION_REVOKED);
                }
                return action.apply(context);
            });
        } catch (CourseAccessDeniedInTxException e) {
            access.recordAccessDenied(e);
            throw new ServiceException(FORBIDDEN);
        }
    }

    CourseAccessDeniedInTxException denied(PlanRequest r, String reason) {
        return guard.deniedException(r.actor(), r.courseId(), null, "STUDY_PLAN", reason,
                r.meta(), r.path(), "STUDY_PLAN");
    }
}
