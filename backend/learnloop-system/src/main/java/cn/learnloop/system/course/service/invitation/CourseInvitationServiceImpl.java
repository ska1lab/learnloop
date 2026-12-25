package cn.learnloop.system.course.service.invitation;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseInvitation;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.entity.CourseMemberEvent;
import cn.learnloop.system.course.domain.enums.CourseInvitationState;
import cn.learnloop.system.course.domain.enums.CourseMemberEventSource;
import cn.learnloop.system.course.domain.enums.CourseMemberEventType;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.invitation.CourseInvitationIssuedVO;
import cn.learnloop.system.course.domain.invitation.CourseInvitationVO;
import cn.learnloop.system.course.domain.invitation.InvitationLookupRow;
import cn.learnloop.system.course.domain.invitation.MobileCourseInvitationJoinVO;
import cn.learnloop.system.course.domain.invitation.MobileCourseInvitationPreviewVO;
import cn.learnloop.system.course.domain.invitation.MobileInvitationCodeBO;
import cn.learnloop.system.course.domain.invitation.OpenCourseInvitationBO;
import cn.learnloop.system.course.domain.invitation.ResetCourseInvitationBO;
import cn.learnloop.system.course.mapper.CourseInvitationMapper;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 课程邀请码管理与学生凭码预览/加入服务实现（Issue #74）。
 * <p>严格锁序：{@code sys_user} → {@code course} → {@code course_member} → {@code sys_session} → {@code course_invitation}。</p>
 * <p>重置与关闭为紧急收权动作，与 {@code sys_audit_outbox} 同事务提交；日志与审计绝不包含邀请码明文或校验值。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseInvitationServiceImpl implements ICourseInvitationService {

    private static final int MAX_CODE_GENERATION_ATTEMPTS = 8;
    private static final int OUTBOX_FLUSH_BATCH_SIZE = 10;

    private final CourseInvitationMapper invitationMapper;
    private final CourseMapper courseMapper;
    private final CourseMemberMapper courseMemberMapper;
    private final CourseMemberEventMapper courseMemberEventMapper;
    private final SysUserMapper sysUserMapper;
    private final SysSessionMapper sysSessionMapper;
    private final SysPermissionMapper sysPermissionMapper;
    private final CourseAccessService courseAccessService;
    private final CourseInvitationCodeCodec codeCodec;
    private final CourseInvitationRateLimiter rateLimiter;
    private final CourseInvitationProperties properties;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public CourseInvitationVO getInvitation(LoginUser actor,
                                            Long courseId,
                                            HttpRequestMeta meta,
                                            String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "QUERY_INVITATION");
        CourseAccessContext ctx = courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        CourseInvitation row = invitationMapper.selectByCourseId(courseId);
        return toVO(courseId, row, ctx.course().getStatus(), nowUtcMicros());
    }

    @Override
    public CourseInvitationIssuedVO openInvitation(LoginUser actor,
                                                   Long courseId,
                                                   OpenCourseInvitationBO bo,
                                                   HttpRequestMeta meta,
                                                   String requestPath) {
        if (bo != null && bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        long validSeconds = resolveValidSeconds(bo != null ? bo.getValidForSeconds() : null);
        Integer expectedVersion = bo != null ? bo.getVersion() : null;
        if (expectedVersion != null && expectedVersion < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "版本号不合法");
        }

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        for (int attempt = 1; attempt <= MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            String rawCode = codeCodec.generateCode();
            String verifier = codeCodec.computeVerifier(rawCode);
            String hint = codeCodec.mask(rawCode);
            try {
                return tx.execute(status -> openInTx(
                        actor, courseId, expectedVersion, validSeconds, rawCode, verifier, hint, meta, requestPath));
            } catch (CourseAccessDeniedInTxException ex) {
                courseAccessService.recordAccessDenied(ex);
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            } catch (DuplicateKeyException ex) {
                if (isVerifierCollision(ex) && attempt < MAX_CODE_GENERATION_ATTEMPTS) {
                    continue;
                }
                if (isVerifierCollision(ex)) {
                    throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "邀请码生成繁忙，请重试");
                }
                throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
            }
        }
        throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "邀请码生成繁忙，请重试");
    }

    private CourseInvitationIssuedVO openInTx(LoginUser actor,
                                              Long courseId,
                                              Integer expectedVersion,
                                              long validSeconds,
                                              String rawCode,
                                              String verifier,
                                              String hint,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, EnumSet.of(CourseStatus.ONGOING), "OPEN_INVITATION");
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:invitation:open", meta, requestPath);
        Course course = ctx.course();
        CourseInvitation existing = invitationMapper.selectByCourseIdForUpdate(courseId);
        LocalDateTime nowUtc = nowUtcMicros();
        LocalDateTime expiresAt = nowUtc.plusSeconds(validSeconds);

        int newVersion;
        if (existing == null) {
            invitationMapper.insertOpenInvitation(courseId, verifier, hint, expiresAt, actor.getUserId(), nowUtc);
            newVersion = 1;
        } else {
            boolean currentlyActive = CourseInvitationState.OPEN.name().equals(existing.getState())
                    && existing.getExpiresAt() != null
                    && existing.getExpiresAt().isAfter(nowUtc);
            if (currentlyActive) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED,
                        "邀请码已开启，如需更换请使用重置功能");
            }
            if (expectedVersion == null || !Objects.equals(existing.getVersion(), expectedVersion)) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
            }
            int updated = invitationMapper.updateOpenInvitation(
                    courseId, expectedVersion, verifier, hint, expiresAt, actor.getUserId(), nowUtc);
            if (updated != 1) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
            }
            newVersion = expectedVersion + 1;
        }

        String operationId = UUID.randomUUID().toString();
        Map<String, Object> detail = buildInvitationAuditDetail(
                course, "OPEN", CourseInvitationState.OPEN.name(), newVersion, validSeconds, operationId, null);
        // 开启邀请码为普通敏感变更：直写审计，失败整笔回滚
        auditLogService.recordInCurrentTx(
                AuditEventType.COURSE_INVITATION_OPENED,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );

        return toIssuedVO(courseId, rawCode, hint, expiresAt, nowUtc, newVersion);
    }

    @Override
    public CourseInvitationIssuedVO resetInvitation(LoginUser actor,
                                                    Long courseId,
                                                    ResetCourseInvitationBO bo,
                                                    HttpRequestMeta meta,
                                                    String requestPath) {
        if (bo == null || bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求参数不正确");
        }
        if (bo.getVersion() == null || bo.getVersion() < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "版本号不合法");
        }
        long validSeconds = resolveValidSeconds(bo.getValidForSeconds());
        Integer expectedVersion = bo.getVersion();

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        for (int attempt = 1; attempt <= MAX_CODE_GENERATION_ATTEMPTS; attempt++) {
            String rawCode = codeCodec.generateCode();
            String verifier = codeCodec.computeVerifier(rawCode);
            String hint = codeCodec.mask(rawCode);
            try {
                return tx.execute(status -> resetInTx(
                        actor, courseId, expectedVersion, validSeconds, rawCode, verifier, hint, meta, requestPath));
            } catch (CourseAccessDeniedInTxException ex) {
                courseAccessService.recordAccessDenied(ex);
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            } catch (DuplicateKeyException ex) {
                if (isVerifierCollision(ex) && attempt < MAX_CODE_GENERATION_ATTEMPTS) {
                    continue;
                }
                if (isVerifierCollision(ex)) {
                    throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "邀请码生成繁忙，请重试");
                }
                throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
            }
        }
        throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "邀请码生成繁忙，请重试");
    }

    private CourseInvitationIssuedVO resetInTx(LoginUser actor,
                                               Long courseId,
                                               Integer expectedVersion,
                                               long validSeconds,
                                               String rawCode,
                                               String verifier,
                                               String hint,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, EnumSet.of(CourseStatus.ONGOING), "RESET_INVITATION");
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:invitation:reset", meta, requestPath);
        Course course = ctx.course();
        CourseInvitation existing = invitationMapper.selectByCourseIdForUpdate(courseId);
        if (existing == null || !CourseInvitationState.OPEN.name().equals(existing.getState())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED,
                    "当前邀请码未开启，请先开启邀请码");
        }
        if (!Objects.equals(existing.getVersion(), expectedVersion)) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }

        LocalDateTime nowUtc = nowUtcMicros();
        LocalDateTime expiresAt = nowUtc.plusSeconds(validSeconds);
        int updated = invitationMapper.updateOpenInvitation(
                courseId, expectedVersion, verifier, hint, expiresAt, actor.getUserId(), nowUtc);
        if (updated != 1) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }
        int newVersion = expectedVersion + 1;

        String operationId = UUID.randomUUID().toString();
        Map<String, Object> detail = buildInvitationAuditDetail(
                course, "RESET", CourseInvitationState.OPEN.name(), newVersion, validSeconds, operationId, null);
        // 重置旧码属于紧急收权：与 sys_audit_outbox 同事务提交
        auditLogService.enqueueOutboxInCurrentTx(
                AuditEventType.COURSE_INVITATION_RESET,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );
        auditLogService.scheduleOutboxFlushAfterCommit(OUTBOX_FLUSH_BATCH_SIZE);

        return toIssuedVO(courseId, rawCode, hint, expiresAt, nowUtc, newVersion);
    }

    @Override
    public CourseInvitationVO closeInvitation(LoginUser actor,
                                              Long courseId,
                                              Integer version,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        if (version == null || version < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "版本号不合法");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> closeInTx(actor, courseId, version, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private CourseInvitationVO closeInTx(LoginUser actor,
                                         Long courseId,
                                         Integer expectedVersion,
                                         HttpRequestMeta meta,
                                         String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, EnumSet.of(CourseStatus.ONGOING), "CLOSE_INVITATION");
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:invitation:close", meta, requestPath);
        Course course = ctx.course();
        CourseInvitation existing = invitationMapper.selectByCourseIdForUpdate(courseId);
        LocalDateTime nowUtc = nowUtcMicros();
        if (existing == null) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED, "当前邀请码未开启");
        }
        if (!Objects.equals(existing.getVersion(), expectedVersion)) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }
        if (CourseInvitationState.CLOSED.name().equals(existing.getState())) {
            return toVO(courseId, existing, course.getStatus(), nowUtc);
        }

        int updated = invitationMapper.closeInvitation(courseId, expectedVersion, nowUtc);
        if (updated != 1) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }
        int newVersion = expectedVersion + 1;

        String operationId = UUID.randomUUID().toString();
        Map<String, Object> detail = buildInvitationAuditDetail(
                course, "CLOSE", CourseInvitationState.CLOSED.name(), newVersion, null, operationId, null);
        // 关闭邀请码属于紧急收权：与 sys_audit_outbox 同事务提交
        auditLogService.enqueueOutboxInCurrentTx(
                AuditEventType.COURSE_INVITATION_CLOSED,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );
        auditLogService.scheduleOutboxFlushAfterCommit(OUTBOX_FLUSH_BATCH_SIZE);

        CourseInvitationVO vo = new CourseInvitationVO();
        vo.setCourseId(String.valueOf(courseId));
        vo.setState(CourseInvitationState.CLOSED.name());
        vo.setCodeHint(null);
        vo.setExpiresAt(null);
        vo.setIssuedAt(UtcTimeUtils.formatUtc(existing.getIssuedAt()));
        vo.setVersion(newVersion);
        vo.setCanManage(true);
        return vo;
    }

    @Override
    public MobileCourseInvitationPreviewVO previewInvitation(LoginUser actor,
                                                             MobileInvitationCodeBO bo,
                                                             HttpRequestMeta meta,
                                                             String requestPath) {
        requireEnabledStudent(actor, "PREVIEW_INVITATION", meta, requestPath);
        String rawCode = validateCodeBO(bo);
        String clientIp = meta != null ? meta.clientIp() : null;
        rateLimiter.assertAllowed(actor.getUserId(), clientIp);

        String normalized = codeCodec.normalize(rawCode);
        if (!codeCodec.isValidFormat(normalized)) {
            rateLimiter.recordFailure(actor.getUserId(), clientIp);
            throw new ServiceException(CourseErrorCodeConstants.COURSE_INVITATION_UNAVAILABLE);
        }

        String verifier = codeCodec.computeVerifier(normalized);
        InvitationLookupRow row;
        try {
            row = invitationMapper.selectOpenByVerifier(verifier);
        } catch (DataAccessException ex) {
            log.error("[course-invitation][db error on preview err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }

        LocalDateTime nowUtc = nowUtcMicros();
        if (!isRowUsable(row, nowUtc)) {
            rateLimiter.recordFailure(actor.getUserId(), clientIp);
            throw new ServiceException(CourseErrorCodeConstants.COURSE_INVITATION_UNAVAILABLE);
        }

        CourseMember member;
        try {
            member = courseMemberMapper.selectMember(row.getCourseId(), actor.getUserId());
        } catch (DataAccessException ex) {
            log.error("[course-invitation][db error on preview member check err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (member != null && CourseMemberStatus.ACTIVE.name().equals(member.getMemberStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_ALREADY_JOINED, "您已加入该课程");
        }
        if (member != null && CourseMemberStatus.REMOVED.name().equals(member.getMemberStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                    "您曾被教师移出该课程，请联系授课教师手动恢复");
        }

        return new MobileCourseInvitationPreviewVO(
                row.getCourseName(),
                row.getClassName(),
                row.getAcademicYear(),
                row.getTerm(),
                row.getOwnerRealName()
        );
    }

    @Override
    public MobileCourseInvitationJoinVO joinByInvitation(LoginUser actor,
                                                         MobileInvitationCodeBO bo,
                                                         HttpRequestMeta meta,
                                                         String requestPath) {
        requireEnabledStudent(actor, "JOIN_BY_INVITATION", meta, requestPath);
        String rawCode = validateCodeBO(bo);
        String clientIp = meta != null ? meta.clientIp() : null;
        rateLimiter.assertAllowed(actor.getUserId(), clientIp);

        String normalized = codeCodec.normalize(rawCode);
        if (!codeCodec.isValidFormat(normalized)) {
            rateLimiter.recordFailure(actor.getUserId(), clientIp);
            throw new ServiceException(CourseErrorCodeConstants.COURSE_INVITATION_UNAVAILABLE);
        }

        String verifier = codeCodec.computeVerifier(normalized);
        InvitationLookupRow candidate;
        try {
            candidate = invitationMapper.selectOpenByVerifier(verifier);
        } catch (DataAccessException ex) {
            log.error("[course-invitation][db error on join lookup err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (candidate == null || candidate.getCourseId() == null) {
            rateLimiter.recordFailure(actor.getUserId(), clientIp);
            throw new ServiceException(CourseErrorCodeConstants.COURSE_INVITATION_UNAVAILABLE);
        }

        Long targetCourseId = candidate.getCourseId();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> joinInTx(actor, targetCourseId, verifier, meta, requestPath));
        } catch (InvitationUnavailableInTxException ex) {
            // 事务释放后再记录失败预算，避免持有 DB 连接等待 Redis
            rateLimiter.recordFailure(actor.getUserId(), clientIp);
            throw new ServiceException(CourseErrorCodeConstants.COURSE_INVITATION_UNAVAILABLE);
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private MobileCourseInvitationJoinVO joinInTx(LoginUser actor,
                                                  Long courseId,
                                                  String verifier,
                                                  HttpRequestMeta meta,
                                                  String requestPath) {
        Long studentId = actor.getUserId();
        // 严格锁序：sys_user -> course -> course_member -> sys_session -> course_invitation
        SysUser user = sysUserMapper.selectByIdForUpdate(studentId);
        if (!isEligibleStudentUser(actor, user)) {
            throw deniedInTx(actor, courseId, null, "JOIN_BY_INVITATION",
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath);
        }

        Course course = courseMapper.selectActiveByIdForUpdate(courseId);
        if (course == null || !CourseStatus.ONGOING.name().equals(course.getStatus())) {
            throw new InvitationUnavailableInTxException();
        }

        CourseMember member = courseMemberMapper.selectMemberForUpdate(courseId, studentId);
        verifyActiveStudentSessionAndPermissionInTx(actor, course, meta, requestPath);

        CourseInvitation invitation = invitationMapper.selectByCourseIdForUpdate(courseId);
        LocalDateTime nowUtc = nowUtcMicros();
        if (invitation == null
                || !CourseInvitationState.OPEN.name().equals(invitation.getState())
                || !Objects.equals(verifier, invitation.getCodeVerifier())
                || invitation.getExpiresAt() == null
                || !invitation.getExpiresAt().isAfter(nowUtc)) {
            throw new InvitationUnavailableInTxException();
        }

        String beforeStatus = null;
        if (member == null) {
            invitationMapper.insertStudentMemberFromInvitation(courseId, studentId, nowUtc);
        } else {
            if (!CourseMemberRole.STUDENT.name().equals(member.getMemberRole())) {
                throw deniedInTx(actor, courseId, course.getCourseNo(), "JOIN_BY_INVITATION",
                        CourseAccessService.REASON_ROLE_MISMATCH, meta, requestPath);
            }
            if (CourseMemberStatus.ACTIVE.name().equals(member.getMemberStatus())) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_ALREADY_JOINED, "您已加入该课程");
            }
            if (CourseMemberStatus.REMOVED.name().equals(member.getMemberStatus())) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                        "您曾被教师移出该课程，请联系授课教师手动恢复");
            }
            int updated = invitationMapper.rejoinLeftStudentMemberFromInvitation(courseId, studentId, nowUtc);
            if (updated != 1) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                        "当前成员状态不允许凭邀请码加入");
            }
            beforeStatus = CourseMemberStatus.LEFT.name();
        }

        String operationId = UUID.randomUUID().toString();
        CourseMemberEvent event = new CourseMemberEvent();
        event.setCourseId(courseId);
        event.setUserId(studentId);
        event.setActorUserId(studentId);
        event.setOperationId(operationId);
        event.setEventType(CourseMemberEventType.STUDENT_JOINED_BY_CODE.name());
        event.setBeforeStatus(beforeStatus);
        event.setAfterStatus(CourseMemberStatus.ACTIVE.name());
        event.setSource(CourseMemberEventSource.INVITATION_CODE.name());
        event.setOccurredAt(nowUtc);
        courseMemberEventMapper.insertEvent(event);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(courseId));
        detail.put("courseNo", course.getCourseNo());
        detail.put("memberRole", CourseMemberRole.STUDENT.name());
        detail.put("action", CourseMemberEventType.STUDENT_JOINED_BY_CODE.name());
        if (beforeStatus != null) {
            detail.put("oldStatus", beforeStatus);
        }
        detail.put("newStatus", CourseMemberStatus.ACTIVE.name());
        detail.put("invitationVersion", invitation.getVersion());
        detail.put("operationId", operationId);

        // 普通敏感变更：直写审计，失败整笔回滚
        auditLogService.recordInCurrentTx(
                AuditEventType.COURSE_STUDENT_JOINED_BY_CODE,
                studentId,
                studentId,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );

        return new MobileCourseInvitationJoinVO(
                String.valueOf(course.getId()),
                course.getName(),
                course.getClassName()
        );
    }

    private void verifyActiveStudentSessionAndPermissionInTx(LoginUser actor,
                                                             Course course,
                                                             HttpRequestMeta meta,
                                                             String requestPath) {
        Long sessionId = actor.getSessionId();
        if (sessionId == null) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), "JOIN_BY_INVITATION",
                    CourseAccessService.REASON_SESSION_INVALID, meta, requestPath);
        }
        SysSession session = sysSessionMapper.selectByIdForUpdate(sessionId);
        LocalDateTime nowUtc = nowUtcMicros();
        if (session == null
                || !Objects.equals(actor.getUserId(), session.getUserId())
                || session.getRevokedAt() != null
                || session.getExpiresAt() == null
                || !session.getExpiresAt().isAfter(nowUtc)) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), "JOIN_BY_INVITATION",
                    CourseAccessService.REASON_SESSION_INVALID, meta, requestPath);
        }
        var permissions = sysPermissionMapper.selectPermissionCodesByUserId(actor.getUserId());
        if (permissions == null || !permissions.contains("course:invitation:join")) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), "JOIN_BY_INVITATION",
                    CourseAccessService.REASON_PERMISSION_REVOKED, meta, requestPath);
        }
    }

    private void requireEnabledStudent(LoginUser actor, String action, HttpRequestMeta meta, String requestPath) {
        if (actor == null || actor.getUserId() == null) {
            courseAccessService.recordAccessDenied(actor, null, null, action,
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        SysUser user;
        try {
            user = sysUserMapper.selectById(actor.getUserId());
        } catch (DataAccessException ex) {
            log.error("[course-invitation][db error on student check err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (!isEligibleStudentUser(actor, user)) {
            courseAccessService.recordAccessDenied(actor, null, null, action,
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private static boolean isEligibleStudentUser(LoginUser actor, SysUser user) {
        return user != null
                && !Boolean.TRUE.equals(user.getDeleted())
                && UserStatus.ENABLED.getCode().equals(user.getStatus())
                && Objects.equals(actor.getUserType(), user.getUserType())
                && UserType.STUDENT.getCode().equals(user.getUserType())
                && ClientType.MOBILE.getCode().equals(actor.getClientType());
    }

    private static String validateCodeBO(MobileInvitationCodeBO bo) {
        if (bo == null || bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求参数不正确");
        }
        if (bo.getCode() == null || bo.getCode().isBlank()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请输入邀请码");
        }
        return bo.getCode();
    }

    private long resolveValidSeconds(Long requested) {
        long defaultSeconds = properties.getDefaultValidSeconds();
        long effective = requested != null ? requested : defaultSeconds;
        List<Long> allowed = properties.getAllowedValidSeconds();
        if (allowed == null || !allowed.contains(effective)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "邀请码有效期仅支持 24 小时、7 天或 30 天");
        }
        return effective;
    }

    private static boolean isRowUsable(InvitationLookupRow row, LocalDateTime nowUtc) {
        return row != null
                && !Boolean.TRUE.equals(row.getCourseDeleted())
                && CourseStatus.ONGOING.name().equals(row.getCourseStatus())
                && CourseInvitationState.OPEN.name().equals(row.getInvitationState())
                && row.getExpiresAt() != null
                && row.getExpiresAt().isAfter(nowUtc);
    }

    private CourseInvitationVO toVO(Long courseId, CourseInvitation row, String courseStatus, LocalDateTime nowUtc) {
        CourseInvitationVO vo = new CourseInvitationVO();
        vo.setCourseId(String.valueOf(courseId));
        vo.setCanManage(CourseStatus.ONGOING.name().equals(courseStatus));
        if (row == null || CourseInvitationState.CLOSED.name().equals(row.getState())) {
            vo.setState(CourseInvitationState.CLOSED.name());
            vo.setCodeHint(null);
            vo.setExpiresAt(null);
            vo.setIssuedAt(row != null ? UtcTimeUtils.formatUtc(row.getIssuedAt()) : null);
            vo.setVersion(row != null ? row.getVersion() : null);
            return vo;
        }
        boolean expired = row.getExpiresAt() == null || !row.getExpiresAt().isAfter(nowUtc);
        vo.setState(expired ? CourseInvitationState.EXPIRED.name() : CourseInvitationState.OPEN.name());
        vo.setCodeHint(row.getCodeHint());
        vo.setExpiresAt(UtcTimeUtils.formatUtc(row.getExpiresAt()));
        vo.setIssuedAt(UtcTimeUtils.formatUtc(row.getIssuedAt()));
        vo.setVersion(row.getVersion());
        return vo;
    }

    private static CourseInvitationIssuedVO toIssuedVO(Long courseId,
                                                       String rawCode,
                                                       String hint,
                                                       LocalDateTime expiresAt,
                                                       LocalDateTime issuedAt,
                                                       int version) {
        CourseInvitationIssuedVO vo = new CourseInvitationIssuedVO();
        vo.setCourseId(String.valueOf(courseId));
        vo.setState(CourseInvitationState.OPEN.name());
        vo.setCode(rawCode);
        vo.setCodeHint(hint);
        vo.setExpiresAt(UtcTimeUtils.formatUtc(expiresAt));
        vo.setIssuedAt(UtcTimeUtils.formatUtc(issuedAt));
        vo.setVersion(version);
        vo.setCanManage(true);
        return vo;
    }

    private static Map<String, Object> buildInvitationAuditDetail(Course course,
                                                                  String action,
                                                                  String state,
                                                                  Integer version,
                                                                  Long validForSeconds,
                                                                  String operationId,
                                                                  String reason) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(course.getId()));
        detail.put("courseNo", course.getCourseNo());
        detail.put("action", action);
        detail.put("invitationState", state);
        if (version != null) {
            detail.put("invitationVersion", version);
        }
        if (validForSeconds != null) {
            detail.put("validForSeconds", validForSeconds);
        }
        if (reason != null) {
            detail.put("reason", reason);
        }
        detail.put("operationId", operationId);
        return detail;
    }

    private CourseAccessDeniedInTxException deniedInTx(LoginUser actor,
                                                       Long courseId,
                                                       String courseNo,
                                                       String action,
                                                       String reasonCode,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        return new CourseAccessDeniedInTxException(
                actor != null ? actor.getUserId() : null,
                actor != null ? actor.getSessionId() : null,
                actor != null ? actor.getClientType() : null,
                meta != null ? meta.clientIp() : null,
                courseId,
                courseNo,
                action,
                reasonCode,
                requestPath,
                null
        );
    }

    private static boolean isVerifierCollision(DuplicateKeyException ex) {
        String msg = ex.getMessage();
        Throwable cause = ex.getMostSpecificCause();
        String causeMsg = cause != null ? cause.getMessage() : null;
        return (msg != null && msg.contains("uk_course_invitation_verifier_open"))
                || (causeMsg != null && causeMsg.contains("uk_course_invitation_verifier_open"));
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    private static final class InvitationUnavailableInTxException extends RuntimeException {
    }
}
