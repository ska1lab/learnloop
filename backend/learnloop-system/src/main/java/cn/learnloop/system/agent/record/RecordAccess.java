package cn.learnloop.system.agent.record;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.system.agent.mapper.LearningRecordMapper;
import cn.learnloop.system.agent.service.AgentAccessGuard;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.service.access.*;
import cn.learnloop.system.system.domain.enums.ClientType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.Set;
import java.util.function.Function;
import static cn.learnloop.common.exception.enums.GlobalErrorCodeConstants.*;

@Component
@RequiredArgsConstructor
public class RecordAccess {
    static final String MANAGE = "course:record:manage";
    static final String GENERATE = "course:agent:record:generate";
    private final CourseAccessService access;
    private final PlatformTransactionManager transactions;
    private final AgentAccessGuard guard;
    private final LearningRecordMapper records;
    private final KnowledgePointMapper points;

    <T> T inCourse(RecordRequest r, boolean write, boolean ai, Function<CourseAccessContext,T> action) {
        var allowed = write ? Set.of(CourseStatus.ONGOING) : Set.of(CourseStatus.ONGOING, CourseStatus.ARCHIVED);
        var requirement = new CourseAccessRequirement(CourseMemberRole.STUDENT, false, allowed, "LEARNING_RECORD");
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

    CourseAccessDeniedInTxException denied(RecordRequest r, String reason) {
        return guard.deniedException(r.actor(), r.courseId(), null, "LEARNING_RECORD", reason, r.meta(), r.path(), "LEARNING_RECORD");
    }

    LearningRecord owned(RecordRequest r, Long id) {
        var row = records.find(r, id);
        if (row == null) throw denied(r, CourseAccessService.REASON_RESOURCE_MISMATCH);
        return row;
    }

    Integer pointVersion(RecordRequest r, Long id) {
        Integer version = activePointVersion(r, id);
        if (id != null && version == null) throw new ServiceException(BAD_REQUEST, "请选择有效的本课知识点");
        return version;
    }

    Integer activePointVersion(RecordRequest r, Long id) {
        return validatePointVersion(r, id, true);
    }

    Integer readablePointVersion(RecordRequest r, Long id) {
        return validatePointVersion(r, id, false);
    }

    void requireReadablePoint(RecordRequest r, Long id) {
        if (id != null && readablePointVersion(r, id) == null) {
            throw new ServiceException(BAD_REQUEST, "请选择有效的本课知识点");
        }
    }

    private Integer validatePointVersion(RecordRequest r, Long id, boolean lock) {
        if (id == null) return null;
        KnowledgePoint point = lock ? points.selectAnyByIdForUpdate(id) : points.selectAnyById(id);
        if (point == null || !r.courseId().equals(point.getCourseId())) throw denied(r, CourseAccessService.REASON_RESOURCE_MISMATCH);
        if (Boolean.TRUE.equals(point.getDeleted()) || !"POINT".equals(point.getNodeType()) || !"ACTIVE".equals(point.getStatus())) {
            return null;
        }
        return point.getVersion();
    }
}
