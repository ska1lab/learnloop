package cn.learnloop.system.course.service.invitation;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseInvitation;
import cn.learnloop.system.course.domain.enums.CourseInvitationState;
import cn.learnloop.system.course.mapper.CourseInvitationMapper;
import cn.learnloop.system.course.service.lifecycle.CourseArchiveHook;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 课程归档钩子：在同一归档事务内立即关闭有效邀请码并清空校验值，确保恢复时不复用旧码。
 */
@Component
@RequiredArgsConstructor
public class CourseInvitationArchiveHook implements CourseArchiveHook {

    private final CourseInvitationMapper invitationMapper;
    private final AuditLogService auditLogService;

    @Override
    public void onCourseArchivedInTx(Course course, Long actorUserId, String operationId, LocalDateTime archivedAt) {
        CourseInvitation existing = invitationMapper.selectByCourseIdForUpdate(course.getId());
        if (existing == null || !CourseInvitationState.OPEN.name().equals(existing.getState())) {
            return;
        }
        if (invitationMapper.closeInvitation(course.getId(), existing.getVersion(), archivedAt) != 1) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(course.getId()));
        detail.put("courseNo", course.getCourseNo());
        detail.put("action", "CLOSE_ON_ARCHIVE");
        detail.put("invitationState", CourseInvitationState.CLOSED.name());
        detail.put("invitationVersion", existing.getVersion() + 1);
        detail.put("operationId", operationId);
        detail.put("reason", "COURSE_ARCHIVED");
        auditLogService.enqueueOutboxInCurrentTx(
                AuditEventType.COURSE_INVITATION_CLOSED,
                actorUserId,
                null,
                null,
                ClientType.WEB.getCode(),
                null,
                true,
                "COURSE_ARCHIVED",
                detail
        );
        auditLogService.scheduleOutboxFlushAfterCommit(10);
    }
}
