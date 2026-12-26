package cn.learnloop.system.course.service.student;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.entity.CourseMemberEvent;
import cn.learnloop.system.course.domain.enums.CourseMemberEventSource;
import cn.learnloop.system.course.domain.enums.CourseMemberEventType;
import cn.learnloop.system.course.domain.enums.CourseMemberJoinSource;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.TaskAssignmentSource;
import cn.learnloop.system.course.domain.student.CourseMemberAddBO;
import cn.learnloop.system.course.domain.student.CourseMemberEventItemVO;
import cn.learnloop.system.course.domain.student.CourseMemberEventPageQueryBO;
import cn.learnloop.system.course.domain.student.CourseMemberEventQueryRow;
import cn.learnloop.system.course.domain.student.CourseMemberItemVO;
import cn.learnloop.system.course.domain.student.CourseMemberLookupBO;
import cn.learnloop.system.course.domain.student.CourseMemberLookupVO;
import cn.learnloop.system.course.domain.student.CourseMemberPageQueryBO;
import cn.learnloop.system.course.domain.student.CourseStudentMemberQueryRow;
import cn.learnloop.system.course.domain.student.StudentLookupCandidateRow;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.mapper.CourseStudentMemberMapper;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import cn.learnloop.system.course.service.task.ICourseTaskAssignmentService;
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
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * 课程学生成员管理与全课程成员变更记录服务实现（Issue #73）。
 * <p>严格遵循全局锁顺序：{@code sys_user}（ID 升序）→ {@code course} → {@code course_member}（ID 升序）→ {@code sys_session}。</p>
 * <p>紧急收权（移除学生）与 {@code sys_audit_outbox} 同事务提交并在提交后异步尽力补写。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseStudentMemberServiceImpl implements ICourseStudentMemberService {

    private static final int OUTBOX_FLUSH_BATCH_SIZE = 10;

    private final CourseMapper courseMapper;
    private final CourseMemberMapper courseMemberMapper;
    private final CourseMemberEventMapper courseMemberEventMapper;
    private final CourseStudentMemberMapper studentMemberMapper;
    private final SysUserMapper sysUserMapper;
    private final SysSessionMapper sysSessionMapper;
    private final SysPermissionMapper sysPermissionMapper;
    private final CourseAccessService courseAccessService;
    private final CourseStudentLookupRateLimiter lookupRateLimiter;
    private final ICourseTaskAssignmentService taskAssignmentService;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public PageResult<CourseMemberItemVO> pageStudentMembers(LoginUser actor,
                                                             Long courseId,
                                                             CourseMemberPageQueryBO query,
                                                             HttpRequestMeta meta,
                                                             String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "LIST_STUDENT_MEMBERS");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);

        if (query == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "查询参数不能为空");
        }
        String memberStatus = normalizeOptionalStatus(query.getMemberStatus());
        String className = CourseRules.trimToNull(query.getClassName());
        String keywordPattern = CourseRules.escapeLikePattern(query.getKeyword());

        long total = studentMemberMapper.countStudentMembers(courseId, memberStatus, className, keywordPattern);
        if (total == 0L) {
            return PageResult.empty(0L);
        }
        long offset = (long) (query.getPageNo() - 1) * query.getPageSize();
        List<CourseStudentMemberQueryRow> rows = studentMemberMapper.selectStudentMemberPage(
                courseId, memberStatus, className, keywordPattern, offset, query.getPageSize());
        List<CourseMemberItemVO> list = new ArrayList<>(rows.size());
        for (CourseStudentMemberQueryRow row : rows) {
            list.add(toMemberItemVO(row));
        }
        return new PageResult<>(list, total);
    }

    @Override
    public PageResult<CourseMemberEventItemVO> pageCourseMemberEvents(LoginUser actor,
                                                                      Long courseId,
                                                                      CourseMemberEventPageQueryBO query,
                                                                      HttpRequestMeta meta,
                                                                      String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "LIST_MEMBER_EVENTS");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);

        if (query == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "查询参数不能为空");
        }
        String memberRole = normalizeOptionalRole(query.getMemberRole());
        String eventType = normalizeOptionalEventType(query.getEventType());

        long total = studentMemberMapper.countCourseMemberEvents(courseId, memberRole, eventType);
        if (total == 0L) {
            return PageResult.empty(0L);
        }
        long offset = (long) (query.getPageNo() - 1) * query.getPageSize();
        List<CourseMemberEventQueryRow> rows = studentMemberMapper.selectCourseMemberEventPage(
                courseId, memberRole, eventType, offset, query.getPageSize());
        List<CourseMemberEventItemVO> list = new ArrayList<>(rows.size());
        for (CourseMemberEventQueryRow row : rows) {
            list.add(toEventItemVO(row));
        }
        return new PageResult<>(list, total);
    }

    @Override
    public CourseMemberLookupVO lookupStudent(LoginUser actor,
                                              Long courseId,
                                              CourseMemberLookupBO bo,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "LOOKUP_STUDENT");
        var ctx = courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);

        if (bo == null || bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求参数不正确");
        }
        if (!CourseMemberRole.STUDENT.name().equals(trimUpper(bo.getMemberRole()))) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "仅支持查询学生身份");
        }
        String rawUsername = CourseRules.trimToNull(bo.getUsername());
        if (rawUsername == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学号不能为空");
        }

        if (CourseStatus.ARCHIVED.name().equals(ctx.course().getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }

        lookupRateLimiter.checkAndIncrement(actor.getUserId());

        String normalizedUsername = rawUsername.toLowerCase(Locale.ROOT);
        StudentLookupCandidateRow candidate = studentMemberMapper.selectStudentCandidateByNormalizedUsername(normalizedUsername);
        if (!isEligibleEnabledStudent(candidate)) {
            recordLookupDenied(actor, ctx.course(), rawUsername, meta, requestPath);
            throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                    "未找到符合条件的启用学生账号");
        }

        CourseMember existing = courseMemberMapper.selectMember(courseId, candidate.getUserId());
        if (existing != null && CourseMemberStatus.ACTIVE.name().equals(existing.getMemberStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_ALREADY_JOINED,
                    "该学生已是本课程成员");
        }

        CourseMemberLookupVO vo = new CourseMemberLookupVO();
        vo.setUserId(String.valueOf(candidate.getUserId()));
        vo.setUsername(candidate.getUsername());
        vo.setRealName(candidate.getRealName());
        vo.setCollege(candidate.getCollege());
        vo.setMajor(candidate.getMajor());
        vo.setGrade(candidate.getGrade());
        vo.setClassName(candidate.getClassName());
        vo.setMemberRole(CourseMemberRole.STUDENT.name());
        vo.setCurrentMemberStatus(existing != null ? existing.getMemberStatus() : null);
        vo.setRequiresRestoreConfirm(existing != null && CourseMemberStatus.REMOVED.name().equals(existing.getMemberStatus()));
        return vo;
    }

    @Override
    public CourseMemberItemVO addOrRestoreStudent(LoginUser actor,
                                                  Long courseId,
                                                  CourseMemberAddBO bo,
                                                  HttpRequestMeta meta,
                                                  String requestPath) {
        if (bo == null || bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求参数不正确");
        }
        if (!CourseMemberRole.STUDENT.name().equals(trimUpper(bo.getMemberRole()))) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "仅支持添加学生身份");
        }
        Long targetUserId = parsePositiveId(bo.getUserId());
        String expectedUsername = CourseRules.trimToNull(bo.getUsername());
        if (expectedUsername == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学号不能为空");
        }
        boolean confirmRestore = Boolean.TRUE.equals(bo.getConfirmRestore());

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> addOrRestoreInTx(
                    actor, courseId, targetUserId, expectedUsername, confirmRestore, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private CourseMemberItemVO addOrRestoreInTx(LoginUser actor,
                                                Long courseId,
                                                Long targetUserId,
                                                String expectedUsername,
                                                boolean confirmRestore,
                                                HttpRequestMeta meta,
                                                String requestPath) {
        if (actor == null || actor.getUserId() == null) {
            throw deniedInTx(actor, courseId, null, "ADD_STUDENT", CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath);
        }
        Long actorId = actor.getUserId();
        Set<Long> involvedUserIds = sortedUserIds(actorId, targetUserId);
        Map<Long, SysUser> lockedUsers = lockUsersAscending(involvedUserIds);
        SysUser actorUser = lockedUsers.get(actorId);
        if (!isEligibleTeacherActor(actor, actorUser)) {
            throw deniedInTx(actor, courseId, null, "ADD_STUDENT", CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath);
        }

        Course course = courseMapper.selectActiveByIdForUpdate(courseId);
        if (course == null) {
            throw deniedInTx(actor, courseId, null, "ADD_STUDENT", CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath);
        }

        Map<Long, CourseMember> lockedMembers = lockMembersAscending(courseId, involvedUserIds);
        verifyActorMemberSessionAndPermissionInTx(
                actor, course, lockedMembers.get(actorId), "ADD_STUDENT", "course:member:add", meta, requestPath);

        if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }

        SysUser targetUser = lockedUsers.get(targetUserId);
        if (targetUser == null
                || Boolean.TRUE.equals(targetUser.getDeleted())
                || !UserStatus.ENABLED.getCode().equals(targetUser.getStatus())
                || !UserType.STUDENT.getCode().equals(targetUser.getUserType())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                    "目标账号已失效或不满足添加条件，请重新核对");
        }
        if (!expectedUsername.toLowerCase(Locale.ROOT).equals(
                targetUser.getUsername() == null ? "" : targetUser.getUsername().strip().toLowerCase(Locale.ROOT))) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                    "目标学生学号已变更，请重新查询核对");
        }

        CourseMember existing = lockedMembers.get(targetUserId);
        String beforeStatus = null;
        CourseMemberEventType eventType = CourseMemberEventType.STUDENT_ADDED;
        if (existing != null) {
            if (!CourseMemberRole.STUDENT.name().equals(existing.getMemberRole())) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                        "目标账号已以其他身份存在于本课程");
            }
            if (CourseMemberStatus.ACTIVE.name().equals(existing.getMemberStatus())) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_ALREADY_JOINED,
                        "该学生已是本课程成员");
            }
            beforeStatus = existing.getMemberStatus();
            if (CourseMemberStatus.REMOVED.name().equals(beforeStatus)) {
                if (!confirmRestore) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                            "该学生此前由教师移除，请确认恢复后再添加");
                }
                eventType = CourseMemberEventType.STUDENT_RESTORED;
            }
        }

        LocalDateTime nowUtc = nowUtcMicros();
        studentMemberMapper.upsertStudentMemberActive(
                courseId, targetUserId, nowUtc, CourseMemberJoinSource.STUDENT_SINGLE_ADD.name());

        TaskAssignmentSource assignmentSource = beforeStatus == null
                ? TaskAssignmentSource.STUDENT_ADD
                : TaskAssignmentSource.STUDENT_REJOIN;
        taskAssignmentService.backfillMissingForStudentInTx(course, targetUserId, nowUtc, assignmentSource);

        String operationId = UUID.randomUUID().toString();
        insertMemberEvent(courseId, targetUserId, actorId, operationId, eventType,
                beforeStatus, CourseMemberStatus.ACTIVE.name(), CourseMemberEventSource.STUDENT_SINGLE_ADD, nowUtc);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(courseId));
        detail.put("courseNo", course.getCourseNo());
        detail.put("memberRole", CourseMemberRole.STUDENT.name());
        detail.put("action", eventType.name());
        detail.put("oldStatus", beforeStatus);
        detail.put("newStatus", CourseMemberStatus.ACTIVE.name());
        detail.put("operationId", operationId);
        auditLogService.recordInCurrentTx(
                AuditEventType.COURSE_STUDENT_ADDED,
                actorId,
                targetUserId,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );

        CourseStudentMemberQueryRow row = studentMemberMapper.selectStudentMemberDetailRow(courseId, targetUserId);
        return toMemberItemVO(row);
    }

    @Override
    public void removeStudent(LoginUser actor,
                              Long courseId,
                              Long studentUserId,
                              HttpRequestMeta meta,
                              String requestPath) {
        if (studentUserId == null || studentUserId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学生用户 ID 不合法");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            tx.executeWithoutResult(status -> removeStudentInTx(actor, courseId, studentUserId, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private void removeStudentInTx(LoginUser actor,
                                   Long courseId,
                                   Long studentUserId,
                                   HttpRequestMeta meta,
                                   String requestPath) {
        if (actor == null || actor.getUserId() == null) {
            throw deniedInTx(actor, courseId, null, "REMOVE_STUDENT", CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath);
        }
        Long actorId = actor.getUserId();
        Set<Long> involvedUserIds = sortedUserIds(actorId, studentUserId);
        Map<Long, SysUser> lockedUsers = lockUsersAscending(involvedUserIds);
        SysUser actorUser = lockedUsers.get(actorId);
        if (!isEligibleTeacherActor(actor, actorUser)) {
            throw deniedInTx(actor, courseId, null, "REMOVE_STUDENT", CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath);
        }

        Course course = courseMapper.selectActiveByIdForUpdate(courseId);
        if (course == null) {
            throw deniedInTx(actor, courseId, null, "REMOVE_STUDENT", CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath);
        }

        Map<Long, CourseMember> lockedMembers = lockMembersAscending(courseId, involvedUserIds);
        verifyActorMemberSessionAndPermissionInTx(
                actor, course, lockedMembers.get(actorId), "REMOVE_STUDENT", "course:member:remove", meta, requestPath);

        if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }

        // 允许移除已禁用学生：禁用与课程成员状态独立
        CourseMember targetMember = lockedMembers.get(studentUserId);
        if (targetMember == null
                || !CourseMemberRole.STUDENT.name().equals(targetMember.getMemberRole())
                || !CourseMemberStatus.ACTIVE.name().equals(targetMember.getMemberStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                    "该学生当前不在课程中");
        }

        LocalDateTime nowUtc = nowUtcMicros();
        int updated = studentMemberMapper.updateStudentMemberStatus(
                courseId, studentUserId, CourseMemberStatus.ACTIVE.name(), CourseMemberStatus.REMOVED.name(), nowUtc);
        if (updated != 1) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                    "成员状态已变化，请刷新名单后重试");
        }

        String operationId = UUID.randomUUID().toString();
        insertMemberEvent(courseId, studentUserId, actorId, operationId, CourseMemberEventType.STUDENT_REMOVED,
                CourseMemberStatus.ACTIVE.name(), CourseMemberStatus.REMOVED.name(),
                CourseMemberEventSource.TEACHER_MANAGE, nowUtc);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(courseId));
        detail.put("courseNo", course.getCourseNo());
        detail.put("memberRole", CourseMemberRole.STUDENT.name());
        detail.put("action", CourseMemberEventType.STUDENT_REMOVED.name());
        detail.put("oldStatus", CourseMemberStatus.ACTIVE.name());
        detail.put("newStatus", CourseMemberStatus.REMOVED.name());
        detail.put("operationId", operationId);

        // 紧急收权与 sys_audit_outbox 同事务提交；补偿写入失败必须回滚收权，提交后尽力幂等补写。
        auditLogService.enqueueOutboxInCurrentTx(
                AuditEventType.COURSE_STUDENT_REMOVED,
                actorId,
                studentUserId,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );
        auditLogService.scheduleOutboxFlushAfterCommit(OUTBOX_FLUSH_BATCH_SIZE);
    }

    private static Set<Long> sortedUserIds(Long first, Long second) {
        TreeSet<Long> ids = new TreeSet<>();
        ids.add(first);
        ids.add(second);
        return ids;
    }

    private Map<Long, SysUser> lockUsersAscending(Set<Long> userIds) {
        TreeSet<Long> sorted = new TreeSet<>(userIds);
        Map<Long, SysUser> result = new LinkedHashMap<>();
        for (Long uid : sorted) {
            SysUser u = sysUserMapper.selectByIdForUpdate(uid);
            if (u != null) {
                result.put(uid, u);
            }
        }
        return result;
    }

    private Map<Long, CourseMember> lockMembersAscending(Long courseId, Set<Long> userIds) {
        List<CourseMember> list = studentMemberMapper.selectMembersByCourseAndUserIdsForUpdate(courseId, new TreeSet<>(userIds));
        Map<Long, CourseMember> map = new LinkedHashMap<>();
        if (list != null) {
            for (CourseMember member : list) {
                map.put(member.getUserId(), member);
            }
        }
        return map;
    }

    private void verifyActorMemberSessionAndPermissionInTx(LoginUser actor,
                                                           Course course,
                                                           CourseMember actorMember,
                                                           String action,
                                                           String permissionCode,
                                                           HttpRequestMeta meta,
                                                           String requestPath) {
        Long courseId = course.getId();
        String courseNo = course.getCourseNo();
        Long sessionId = actor.getSessionId();
        if (sessionId == null) {
            throw deniedInTx(actor, courseId, courseNo, action, CourseAccessService.REASON_SESSION_INVALID, meta, requestPath);
        }
        SysSession session = sysSessionMapper.selectByIdForUpdate(sessionId);
        LocalDateTime nowUtc = nowUtcMicros();
        if (session == null
                || !Objects.equals(actor.getUserId(), session.getUserId())
                || session.getRevokedAt() != null
                || session.getExpiresAt() == null
                || !session.getExpiresAt().isAfter(nowUtc)) {
            throw deniedInTx(actor, courseId, courseNo, action, CourseAccessService.REASON_SESSION_INVALID, meta, requestPath);
        }
        List<String> perms = sysPermissionMapper.selectPermissionCodesByUserId(actor.getUserId());
        if (perms == null || !perms.contains(permissionCode)) {
            throw deniedInTx(actor, courseId, courseNo, action, CourseAccessService.REASON_PERMISSION_REVOKED, meta, requestPath);
        }
        if (actorMember == null || !CourseMemberStatus.ACTIVE.name().equals(actorMember.getMemberStatus())) {
            throw deniedInTx(actor, courseId, courseNo, action, CourseAccessService.REASON_NOT_MEMBER, meta, requestPath);
        }
        if (!CourseMemberRole.TEACHER.name().equals(actorMember.getMemberRole())) {
            throw deniedInTx(actor, courseId, courseNo, action, CourseAccessService.REASON_ROLE_MISMATCH, meta, requestPath);
        }
    }

    private void insertMemberEvent(Long courseId,
                                   Long userId,
                                   Long actorId,
                                   String operationId,
                                   CourseMemberEventType eventType,
                                   String beforeStatus,
                                   String afterStatus,
                                   CourseMemberEventSource source,
                                   LocalDateTime occurredAt) {
        CourseMemberEvent event = new CourseMemberEvent();
        event.setCourseId(courseId);
        event.setUserId(userId);
        event.setActorUserId(actorId);
        event.setOperationId(operationId);
        event.setEventType(eventType.name());
        event.setBeforeStatus(beforeStatus);
        event.setAfterStatus(afterStatus);
        event.setSource(source.name());
        event.setOccurredAt(occurredAt);
        courseMemberEventMapper.insertEvent(event);
    }

    private void recordLookupDenied(LoginUser actor,
                                    Course course,
                                    String rawUsername,
                                    HttpRequestMeta meta,
                                    String requestPath) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(course.getId()));
        detail.put("courseNo", course.getCourseNo());
        detail.put("memberRole", CourseMemberRole.STUDENT.name());
        detail.put("username", rawUsername.length() <= 64 ? rawUsername : rawUsername.substring(0, 64));
        detail.put("reason", "CANDIDATE_NOT_ELIGIBLE");
        detail.put("path", requestPath);
        auditLogService.recordIndependent(
                AuditEventType.COURSE_MEMBER_LOOKUP_DENIED,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                false,
                "CANDIDATE_NOT_ELIGIBLE",
                detail
        );
    }

    private boolean isEligibleTeacherActor(LoginUser actor, SysUser user) {
        return user != null
                && !Boolean.TRUE.equals(user.getDeleted())
                && UserStatus.ENABLED.getCode().equals(user.getStatus())
                && Objects.equals(actor.getUserType(), user.getUserType())
                && UserType.TEACHER.getCode().equals(user.getUserType())
                && ClientType.WEB.getCode().equals(actor.getClientType());
    }

    private boolean isEligibleEnabledStudent(StudentLookupCandidateRow candidate) {
        return candidate != null
                && !Boolean.TRUE.equals(candidate.getDeleted())
                && UserStatus.ENABLED.getCode().equals(candidate.getStatus())
                && UserType.STUDENT.getCode().equals(candidate.getUserType());
    }

    private CourseAccessDeniedInTxException deniedInTx(LoginUser actor,
                                                       Long courseId,
                                                       String courseNo,
                                                       String action,
                                                       String reason,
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
                reason,
                requestPath,
                null
        );
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    private static Long parsePositiveId(String raw) {
        try {
            long val = Long.parseLong(raw.strip());
            if (val <= 0) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "用户 ID 不合法");
            }
            return val;
        } catch (RuntimeException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "用户 ID 不合法");
        }
    }

    private static String trimUpper(String raw) {
        String trimmed = CourseRules.trimToNull(raw);
        return trimmed == null ? null : trimmed.toUpperCase(Locale.ROOT);
    }

    private static String normalizeOptionalStatus(String raw) {
        String upper = trimUpper(raw);
        if (upper == null) {
            return null;
        }
        try {
            return CourseMemberStatus.valueOf(upper).name();
        } catch (IllegalArgumentException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "成员状态筛选参数不正确");
        }
    }

    private static String normalizeOptionalRole(String raw) {
        String upper = trimUpper(raw);
        if (upper == null) {
            return null;
        }
        try {
            return CourseMemberRole.valueOf(upper).name();
        } catch (IllegalArgumentException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "成员角色筛选参数不正确");
        }
    }

    private static String normalizeOptionalEventType(String raw) {
        String upper = trimUpper(raw);
        if (upper == null) {
            return null;
        }
        try {
            return CourseMemberEventType.valueOf(upper).name();
        } catch (IllegalArgumentException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "成员事件类型筛选参数不正确");
        }
    }

    private static CourseMemberItemVO toMemberItemVO(CourseStudentMemberQueryRow row) {
        CourseMemberItemVO vo = new CourseMemberItemVO();
        vo.setUserId(String.valueOf(row.getUserId()));
        vo.setUsername(row.getUsername());
        vo.setRealName(row.getRealName());
        vo.setCollege(row.getCollege());
        vo.setUserStatus(row.getUserStatus());
        vo.setMemberRole(row.getMemberRole());
        vo.setMemberStatus(row.getMemberStatus());
        vo.setOwner(Objects.equals(row.getOwnerUserId(), row.getUserId()));
        vo.setJoinedAt(UtcTimeUtils.formatUtc(row.getJoinedAt()));
        vo.setEndedAt(UtcTimeUtils.formatUtc(row.getEndedAt()));
        vo.setJoinSource(row.getJoinSource());
        vo.setMajor(row.getMajor());
        vo.setGrade(row.getGrade());
        vo.setClassName(row.getClassName());
        return vo;
    }

    private static CourseMemberEventItemVO toEventItemVO(CourseMemberEventQueryRow row) {
        CourseMemberEventItemVO vo = new CourseMemberEventItemVO();
        vo.setId(String.valueOf(row.getId()));
        vo.setCourseId(String.valueOf(row.getCourseId()));
        vo.setUserId(String.valueOf(row.getUserId()));
        vo.setUsername(row.getUsername());
        vo.setRealName(row.getRealName());
        vo.setMemberRole(row.getMemberRole());
        vo.setActorUserId(String.valueOf(row.getActorUserId()));
        vo.setActorUsername(row.getActorUsername());
        vo.setActorRealName(row.getActorRealName());
        vo.setOperationId(row.getOperationId());
        vo.setEventType(row.getEventType());
        vo.setBeforeStatus(row.getBeforeStatus());
        vo.setAfterStatus(row.getAfterStatus());
        vo.setSource(row.getSource());
        vo.setReason(row.getReason());
        vo.setOccurredAt(UtcTimeUtils.formatUtc(row.getOccurredAt()));
        return vo;
    }
}
