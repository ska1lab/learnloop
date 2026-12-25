package cn.learnloop.system.course.service.team;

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
import cn.learnloop.system.course.domain.team.bo.AddCollaboratorBO;
import cn.learnloop.system.course.domain.team.bo.TeacherLookupBO;
import cn.learnloop.system.course.domain.team.bo.TeacherMemberEventPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.TeacherMemberPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.TransferOwnerBO;
import cn.learnloop.system.course.domain.team.vo.CourseTransferResultVO;
import cn.learnloop.system.course.domain.team.vo.TeacherAccountLookupRow;
import cn.learnloop.system.course.domain.team.vo.TeacherLookupVO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberEventItemVO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberEventRow;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberItemVO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberRow;
import cn.learnloop.system.course.domain.vo.CourseLifecycleRecordVO;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.mapper.CourseTeacherTeamMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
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
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 课程教师团队管理与负责人正常转让服务实现（#72）。
 * <p>写事务严格遵循全局锁序：{@code sys_user(id asc) -> course -> course_member(user_id asc) -> sys_session}，
 * 绝不在持锁事务内调用 {@code REQUIRES_NEW} 审计。移除协作教师与主动退出属于紧急收权，与 {@code sys_audit_outbox} 同事务提交。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseTeacherTeamServiceImpl implements ICourseTeacherTeamService {

    private static final int OUTBOX_FLUSH_BATCH_SIZE = 10;
    private static final Set<CourseStatus> MUTABLE_STATUSES = EnumSet.of(CourseStatus.PREPARING, CourseStatus.ONGOING);

    private final CourseTeacherTeamMapper teamMapper;
    private final CourseMemberMapper courseMemberMapper;
    private final CourseMemberEventMapper courseMemberEventMapper;
    private final SysUserMapper sysUserMapper;
    private final SysSessionMapper sysSessionMapper;
    private final SysPermissionMapper sysPermissionMapper;
    private final CourseAccessService courseAccessService;
    private final CourseTeacherLookupRateLimiter rateLimiter;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Override
    public PageResult<TeacherMemberItemVO> pageTeacherMembers(LoginUser actor,
                                                              Long courseId,
                                                              TeacherMemberPageQueryBO query,
                                                              HttpRequestMeta meta,
                                                              String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "LIST_TEACHER_MEMBERS");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);

        TeacherMemberPageQueryBO effectiveQuery = query != null ? query : new TeacherMemberPageQueryBO();
        String memberStatus = normalizeOptionalStatus(effectiveQuery.getMemberStatus());
        String keywordPattern = CourseRules.escapeLikePattern(effectiveQuery.getKeyword());

        try {
            long total = teamMapper.countTeacherMembers(courseId, memberStatus, keywordPattern);
            if (total == 0L) {
                return PageResult.empty(0L);
            }
            long offset = (long) (effectiveQuery.getPageNo() - 1) * effectiveQuery.getPageSize();
            List<TeacherMemberRow> rows = teamMapper.selectTeacherMemberPage(
                    courseId, memberStatus, keywordPattern, offset, effectiveQuery.getPageSize());
            List<TeacherMemberItemVO> list = new ArrayList<>(rows.size());
            for (TeacherMemberRow row : rows) {
                list.add(toMemberItemVO(row));
            }
            return new PageResult<>(list, total);
        } catch (DataAccessException ex) {
            log.error("[course-team][db error on pageTeacherMembers courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public PageResult<TeacherMemberEventItemVO> pageMemberEvents(LoginUser actor,
                                                                 Long courseId,
                                                                 TeacherMemberEventPageQueryBO query,
                                                                 HttpRequestMeta meta,
                                                                 String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "LIST_MEMBER_EVENTS");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);

        TeacherMemberEventPageQueryBO effectiveQuery = query != null ? query : new TeacherMemberEventPageQueryBO();
        String memberRole = normalizeOptionalMemberRole(effectiveQuery.getMemberRole());
        String eventType = normalizeOptionalEventType(effectiveQuery.getEventType());

        try {
            long total = teamMapper.countCourseMemberEvents(courseId, memberRole, eventType);
            if (total == 0L) {
                return PageResult.empty(0L);
            }
            long offset = (long) (effectiveQuery.getPageNo() - 1) * effectiveQuery.getPageSize();
            List<TeacherMemberEventRow> rows = teamMapper.selectCourseMemberEventPage(
                    courseId, memberRole, eventType, offset, effectiveQuery.getPageSize());
            List<TeacherMemberEventItemVO> list = new ArrayList<>(rows.size());
            for (TeacherMemberEventRow row : rows) {
                list.add(toMemberEventItemVO(row));
            }
            return new PageResult<>(list, total);
        } catch (DataAccessException ex) {
            log.error("[course-team][db error on pageMemberEvents courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public TeacherLookupVO lookupTeacher(LoginUser actor,
                                         Long courseId,
                                         TeacherLookupBO bo,
                                         HttpRequestMeta meta,
                                         String requestPath) {
        if (bo == null || bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求参数不正确");
        }
        String username = CourseTeamRules.trimUsername(bo.getUsername());
        if (username == null || username.length() > CourseTeamRules.MAX_USERNAME_LENGTH) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请输入完整工号");
        }

        // 先完成负责人权限与课程状态校验（ARCHIVED 返回 200002，非负责人 403 + COURSE_ACCESS_DENIED）
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, true, MUTABLE_STATUSES, "LOOKUP_TEACHER");
        CourseAccessContext ctx = courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);

        // Redis 限流（fail-closed：超限 429，Redis 故障 503）
        rateLimiter.consumeTeacherLookup(actor.getUserId(), meta != null ? meta.clientIp() : null);

        TeacherAccountLookupRow target;
        CourseMember existing;
        try {
            target = teamMapper.selectAccountByExactUsername(username);
            if (target == null || Boolean.TRUE.equals(target.getDeleted())) {
                recordLookupDenied(actor, ctx.course(), null, "TEACHER_NOT_FOUND", meta, requestPath);
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET, "未找到匹配的教师账号");
            }
            if (!UserType.TEACHER.getCode().equals(target.getUserType())) {
                recordLookupDenied(actor, ctx.course(), target.getUserId(), "TARGET_ROLE_MISMATCH", meta, requestPath);
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET, "目标账号不是教师身份");
            }
            if (!UserStatus.ENABLED.getCode().equals(target.getUserStatus())) {
                recordLookupDenied(actor, ctx.course(), target.getUserId(), "TARGET_USER_DISABLED", meta, requestPath);
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET, "目标教师账号已禁用");
            }
            existing = courseMemberMapper.selectMember(courseId, target.getUserId());
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[course-team][db error on lookupTeacher courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }

        String currentMemberStatus = null;
        if (existing != null) {
            if (!CourseMemberRole.TEACHER.name().equals(existing.getMemberRole())) {
                recordLookupDenied(actor, ctx.course(), target.getUserId(), "TARGET_ROLE_MISMATCH", meta, requestPath);
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET, "目标账号在本课身份不匹配");
            }
            if (CourseMemberStatus.ACTIVE.name().equals(existing.getMemberStatus())) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_ALREADY_JOINED, "该教师已是本课程成员");
            }
            currentMemberStatus = existing.getMemberStatus();
        }

        TeacherLookupVO vo = new TeacherLookupVO();
        vo.setUserId(String.valueOf(target.getUserId()));
        vo.setUsername(target.getUsername());
        vo.setRealName(target.getRealName());
        vo.setCollege(target.getCollege());
        vo.setProfessionalTitle(target.getProfessionalTitle());
        vo.setMemberRole(CourseMemberRole.TEACHER.name());
        vo.setCurrentMemberStatus(currentMemberStatus);
        vo.setRequiresRestoreConfirm(false);
        return vo;
    }

    @Override
    public TeacherMemberItemVO addCollaborator(LoginUser actor,
                                               Long courseId,
                                               AddCollaboratorBO bo,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        if (bo == null || bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求参数不正确");
        }
        Long targetUserId = CourseTeamRules.parsePositiveUserId(bo.getUserId());
        String expectedUsername = CourseTeamRules.trimUsername(bo.getUsername());
        if (targetUserId == null || expectedUsername == null || courseId == null || courseId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "目标教师信息不正确");
        }
        if (actor == null || actor.getUserId() == null) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, null, "ADD_COLLABORATOR",
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }

        Long actorId = actor.getUserId();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                Map<Long, SysUser> lockedUsers = lockUsersAscending(actorId, targetUserId);
                SysUser actorUser = lockedUsers.get(actorId);
                Course course = lockAndVerifyOwnerAccessInTx(
                        actor, actorUser, courseId, "ADD_COLLABORATOR", meta, requestPath);
                Map<Long, CourseMember> lockedMembers = lockMembersAscending(courseId, actorId, targetUserId);
                verifyOwnerMemberAndSessionAndPermInTx(
                        actor, actorUser, course, lockedMembers.get(actorId),
                        "ADD_COLLABORATOR", "course:member:add", meta, requestPath);
                assertCourseMutableStatus(course);

                if (Objects.equals(course.getOwnerUserId(), targetUserId)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_ALREADY_JOINED, "该教师已是本课程负责人");
                }
                SysUser targetUser = lockedUsers.get(targetUserId);
                if (!isEligibleEnabledTeacher(targetUser)
                        || !CourseTeamRules.sameNormalizedUsername(targetUser.getUsername(), expectedUsername)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                            "目标教师信息已变更或账号不可用，请重新核对");
                }

                LocalDateTime nowUtc = nowUtcMicros();
                CourseMember existingTarget = lockedMembers.get(targetUserId);
                String beforeStatus = null;
                if (existingTarget != null) {
                    if (!CourseMemberRole.TEACHER.name().equals(existingTarget.getMemberRole())) {
                        throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                                "目标账号在本课程中不是教师身份");
                    }
                    if (CourseMemberStatus.ACTIVE.name().equals(existingTarget.getMemberStatus())) {
                        throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_ALREADY_JOINED,
                                "该教师已是本课程成员");
                    }
                    beforeStatus = existingTarget.getMemberStatus();
                    int reactivated = teamMapper.reactivateTeacherMember(
                            courseId, targetUserId, nowUtc, CourseMemberJoinSource.TEACHER_ADD.name());
                    if (reactivated != 1) {
                        throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_ALREADY_JOINED);
                    }
                } else {
                    CourseMember newMember = new CourseMember();
                    newMember.setCourseId(courseId);
                    newMember.setUserId(targetUserId);
                    newMember.setMemberRole(CourseMemberRole.TEACHER.name());
                    newMember.setMemberStatus(CourseMemberStatus.ACTIVE.name());
                    newMember.setJoinedAt(nowUtc);
                    newMember.setEndedAt(null);
                    newMember.setJoinSource(CourseMemberJoinSource.TEACHER_ADD.name());
                    courseMemberMapper.insertMember(newMember);
                }

                String operationId = UUID.randomUUID().toString();
                insertEvent(courseId, targetUserId, actorId, operationId,
                        CourseMemberEventType.TEACHER_ADDED, beforeStatus, CourseMemberStatus.ACTIVE.name(),
                        CourseMemberEventSource.TEACHER_MANAGE, null, nowUtc);

                Map<String, Object> detail = baseAuditDetail(course, "ADD_COLLABORATOR", operationId);
                detail.put("memberRole", CourseMemberRole.TEACHER.name());
                auditLogService.recordInCurrentTx(
                        AuditEventType.COURSE_TEACHER_ADDED,
                        actorId,
                        targetUserId,
                        actor.getSessionId(),
                        actor.getClientType(),
                        meta != null ? meta.clientIp() : null,
                        true,
                        null,
                        detail
                );

                TeacherMemberRow saved = teamMapper.selectTeacherMemberDetail(courseId, targetUserId);
                return toMemberItemVO(saved);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DataAccessException ex) {
            log.error("[course-team][db error on addCollaborator courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public void removeCollaborator(LoginUser actor,
                                   Long courseId,
                                   Long targetUserId,
                                   HttpRequestMeta meta,
                                   String requestPath) {
        if (courseId == null || courseId <= 0 || targetUserId == null || targetUserId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "参数不正确");
        }
        if (actor == null || actor.getUserId() == null) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, null, "REMOVE_COLLABORATOR",
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }

        Long actorId = actor.getUserId();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            tx.executeWithoutResult(status -> {
                Map<Long, SysUser> lockedUsers = lockUsersAscending(actorId, targetUserId);
                SysUser actorUser = lockedUsers.get(actorId);
                Course course = lockAndVerifyOwnerAccessInTx(
                        actor, actorUser, courseId, "REMOVE_COLLABORATOR", meta, requestPath);
                Map<Long, CourseMember> lockedMembers = lockMembersAscending(courseId, actorId, targetUserId);
                verifyOwnerMemberAndSessionAndPermInTx(
                        actor, actorUser, course, lockedMembers.get(actorId),
                        "REMOVE_COLLABORATOR", "course:member:remove", meta, requestPath);
                assertCourseMutableStatus(course);

                if (Objects.equals(course.getOwnerUserId(), targetUserId)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                            "不能移除课程负责人，请先转让负责人");
                }
                CourseMember targetMember = lockedMembers.get(targetUserId);
                if (targetMember == null
                        || !CourseMemberRole.TEACHER.name().equals(targetMember.getMemberRole())
                        || !CourseMemberStatus.ACTIVE.name().equals(targetMember.getMemberStatus())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                            "目标教师当前不是本课程有效协作教师");
                }

                LocalDateTime nowUtc = nowUtcMicros();
                int updated = teamMapper.endTeacherMember(
                        courseId, targetUserId, CourseMemberStatus.REMOVED.name(), nowUtc);
                if (updated != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                            "目标教师成员状态已变化，请刷新后重试");
                }

                String operationId = UUID.randomUUID().toString();
                insertEvent(courseId, targetUserId, actorId, operationId,
                        CourseMemberEventType.TEACHER_REMOVED,
                        CourseMemberStatus.ACTIVE.name(), CourseMemberStatus.REMOVED.name(),
                        CourseMemberEventSource.TEACHER_MANAGE, null, nowUtc);

                // 紧急收权：与 sys_audit_outbox 同事务提交，失败则回滚收权操作
                Map<String, Object> detail = baseAuditDetail(course, "REMOVE_COLLABORATOR", operationId);
                detail.put("memberRole", CourseMemberRole.TEACHER.name());
                auditLogService.enqueueOutboxInCurrentTx(
                        AuditEventType.COURSE_TEACHER_REMOVED,
                        actorId,
                        targetUserId,
                        actor.getSessionId(),
                        actor.getClientType(),
                        meta != null ? meta.clientIp() : null,
                        true,
                        "TEACHER_REMOVED",
                        detail
                );
                auditLogService.scheduleOutboxFlushAfterCommit(OUTBOX_FLUSH_BATCH_SIZE);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DataAccessException ex) {
            log.error("[course-team][db error on removeCollaborator courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public void leaveCourse(LoginUser actor,
                            Long courseId,
                            HttpRequestMeta meta,
                            String requestPath) {
        if (courseId == null || courseId <= 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "课程标识不正确");
        }
        if (actor == null || actor.getUserId() == null) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, null, "TEACHER_LEAVE",
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }

        Long actorId = actor.getUserId();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            tx.executeWithoutResult(status -> {
                SysUser actorUser = sysUserMapper.selectByIdForUpdate(actorId);
                if (!isEligibleWebTeacherActor(actor, actorUser)) {
                    throw deniedInTx(actor, courseId, null, "TEACHER_LEAVE",
                            CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath);
                }
                Course course = teamMapper.selectActiveCourseByIdForUpdate(courseId);
                if (course == null) {
                    throw deniedInTx(actor, courseId, null, "TEACHER_LEAVE",
                            CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath);
                }
                CourseMember actorMember = teamMapper.selectMemberForUpdate(courseId, actorId);
                verifySessionAndPermInTx(actor, course, "TEACHER_LEAVE", "course:member:leave", meta, requestPath);
                if (actorMember == null
                        || !CourseMemberStatus.ACTIVE.name().equals(actorMember.getMemberStatus())
                        || !CourseMemberRole.TEACHER.name().equals(actorMember.getMemberRole())) {
                    throw deniedInTx(actor, course.getId(), course.getCourseNo(), "TEACHER_LEAVE",
                            CourseAccessService.REASON_NOT_MEMBER, meta, requestPath);
                }
                assertCourseMutableStatus(course);

                if (Objects.equals(course.getOwnerUserId(), actorId)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                            "课程负责人不能直接退出，请先转让负责人");
                }

                LocalDateTime nowUtc = nowUtcMicros();
                int updated = teamMapper.endTeacherMember(
                        courseId, actorId, CourseMemberStatus.LEFT.name(), nowUtc);
                if (updated != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                            "当前成员状态已变化，请刷新后重试");
                }

                String operationId = UUID.randomUUID().toString();
                insertEvent(courseId, actorId, actorId, operationId,
                        CourseMemberEventType.TEACHER_LEFT,
                        CourseMemberStatus.ACTIVE.name(), CourseMemberStatus.LEFT.name(),
                        CourseMemberEventSource.SELF_LEAVE, null, nowUtc);

                // 紧急收权：与 sys_audit_outbox 同事务提交
                Map<String, Object> detail = baseAuditDetail(course, "TEACHER_LEAVE", operationId);
                detail.put("memberRole", CourseMemberRole.TEACHER.name());
                auditLogService.enqueueOutboxInCurrentTx(
                        AuditEventType.COURSE_TEACHER_LEFT,
                        actorId,
                        actorId,
                        actor.getSessionId(),
                        actor.getClientType(),
                        meta != null ? meta.clientIp() : null,
                        true,
                        "TEACHER_LEFT",
                        detail
                );
                auditLogService.scheduleOutboxFlushAfterCommit(OUTBOX_FLUSH_BATCH_SIZE);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DataAccessException ex) {
            log.error("[course-team][db error on leaveCourse courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public CourseTransferResultVO transferOwner(LoginUser actor,
                                                Long courseId,
                                                TransferOwnerBO bo,
                                                HttpRequestMeta meta,
                                                String requestPath) {
        if (bo == null || bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求参数不正确");
        }
        Long targetUserId = CourseTeamRules.parsePositiveUserId(bo.getTargetUserId());
        if (courseId == null || courseId <= 0 || targetUserId == null || bo.getVersion() == null || bo.getVersion() < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "转让参数不正确");
        }
        if (actor == null || actor.getUserId() == null) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, null, "TRANSFER_OWNER",
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }

        Long actorId = actor.getUserId();
        Integer expectedVersion = bo.getVersion();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                Map<Long, SysUser> lockedUsers = lockUsersAscending(actorId, targetUserId);
                SysUser actorUser = lockedUsers.get(actorId);
                Course course = lockAndVerifyOwnerAccessInTx(
                        actor, actorUser, courseId, "TRANSFER_OWNER", meta, requestPath);
                Map<Long, CourseMember> lockedMembers = lockMembersAscending(courseId, actorId, targetUserId);
                verifyOwnerMemberAndSessionAndPermInTx(
                        actor, actorUser, course, lockedMembers.get(actorId),
                        "TRANSFER_OWNER", "course:course:transfer", meta, requestPath);

                // 授权后先校验版本，避免并发转让下旧版本误报其他业务错误
                if (!Objects.equals(course.getVersion(), expectedVersion)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }
                assertCourseMutableStatus(course);

                if (Objects.equals(actorId, targetUserId)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_TRANSFER_CONFLICT,
                            "不能转让给自己");
                }
                SysUser targetUser = lockedUsers.get(targetUserId);
                if (!isEligibleEnabledTeacher(targetUser)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_TRANSFER_CONFLICT,
                            "目标账号不是已启用的教师");
                }
                CourseMember targetMember = lockedMembers.get(targetUserId);
                if (targetMember == null
                        || !CourseMemberRole.TEACHER.name().equals(targetMember.getMemberRole())
                        || !CourseMemberStatus.ACTIVE.name().equals(targetMember.getMemberStatus())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_TRANSFER_CONFLICT,
                            "目标教师不是本课程有效协作教师");
                }

                String dupStatus = teamMapper.selectDuplicateOfferingStatus(
                        targetUserId, course.getAcademicYear(), course.getTerm(),
                        course.getName(), course.getClassName(), course.getId());
                if (dupStatus != null) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_DUPLICATE_OFFERING,
                            "目标教师已有同学期同名同班课程，已拒绝转让且未更改双方身份");
                }

                LocalDateTime nowUtc = nowUtcMicros();
                String operationId = UUID.randomUUID().toString();
                String actorKey = String.valueOf(actorId);
                String updatedHistory = appendHistory(course.getLifecycleHistory(), new CourseLifecycleRecordVO(
                        "TRANSFER",
                        course.getStatus(),
                        course.getStatus(),
                        actorKey,
                        operationId,
                        UtcTimeUtils.formatUtc(nowUtc)
                ));

                int updated = teamMapper.updateCourseOwnerForTransfer(
                        course.getId(), actorId, expectedVersion, targetUserId, updatedHistory, actorKey, nowUtc);
                if (updated != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                // 双方共享同一 operationId，原负责人与新负责人均保持 ACTIVE TEACHER 身份
                insertEvent(course.getId(), actorId, actorId, operationId,
                        CourseMemberEventType.OWNER_TRANSFERRED_OUT,
                        CourseMemberStatus.ACTIVE.name(), CourseMemberStatus.ACTIVE.name(),
                        CourseMemberEventSource.TEACHER_TRANSFER, null, nowUtc);
                insertEvent(course.getId(), targetUserId, actorId, operationId,
                        CourseMemberEventType.OWNER_TRANSFERRED_IN,
                        CourseMemberStatus.ACTIVE.name(), CourseMemberStatus.ACTIVE.name(),
                        CourseMemberEventSource.TEACHER_TRANSFER, null, nowUtc);

                Map<String, Object> detail = baseAuditDetail(course, "TRANSFER", operationId);
                detail.put("oldCourseStatus", course.getStatus());
                detail.put("newCourseStatus", course.getStatus());
                auditLogService.recordInCurrentTx(
                        AuditEventType.COURSE_OWNER_TRANSFERRED,
                        actorId,
                        targetUserId,
                        actor.getSessionId(),
                        actor.getClientType(),
                        meta != null ? meta.clientIp() : null,
                        true,
                        "TEACHER_TRANSFER",
                        detail
                );

                return new CourseTransferResultVO(
                        String.valueOf(course.getId()),
                        course.getCourseNo(),
                        course.getStatus(),
                        String.valueOf(actorId),
                        String.valueOf(targetUserId),
                        targetUser.getUsername(),
                        targetUser.getRealName(),
                        expectedVersion + 1,
                        operationId,
                        UtcTimeUtils.formatUtc(nowUtc)
                );
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            String hint = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
            if (hint != null && hint.contains("uk_course_owner_offering_active")) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_DUPLICATE_OFFERING,
                        "目标教师已有同学期同名同班课程，已拒绝转让且未更改双方身份");
            }
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        } catch (DataAccessException ex) {
            log.error("[course-team][db error on transferOwner courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private Map<Long, SysUser> lockUsersAscending(Long idA, Long idB) {
        Map<Long, SysUser> locked = new HashMap<>(2);
        for (Long id : CourseTeamRules.sortedUniqueLockIds(idA, idB)) {
            locked.put(id, sysUserMapper.selectByIdForUpdate(id));
        }
        return locked;
    }

    private Map<Long, CourseMember> lockMembersAscending(Long courseId, Long idA, Long idB) {
        Map<Long, CourseMember> locked = new HashMap<>(2);
        for (Long id : CourseTeamRules.sortedUniqueLockIds(idA, idB)) {
            locked.put(id, teamMapper.selectMemberForUpdate(courseId, id));
        }
        return locked;
    }

    private Course lockAndVerifyOwnerAccessInTx(LoginUser actor,
                                                SysUser actorUser,
                                                Long courseId,
                                                String action,
                                                HttpRequestMeta meta,
                                                String requestPath) {
        if (!isEligibleWebTeacherActor(actor, actorUser)) {
            throw deniedInTx(actor, courseId, null, action,
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath);
        }
        Course course = teamMapper.selectActiveCourseByIdForUpdate(courseId);
        if (course == null) {
            throw deniedInTx(actor, courseId, null, action,
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath);
        }
        if (!Objects.equals(course.getOwnerUserId(), actor.getUserId())) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), action,
                    CourseAccessService.REASON_OWNER_REQUIRED, meta, requestPath);
        }
        return course;
    }

    private void verifyOwnerMemberAndSessionAndPermInTx(LoginUser actor,
                                                        SysUser actorUser,
                                                        Course course,
                                                        CourseMember actorMember,
                                                        String action,
                                                        String requiredPermission,
                                                        HttpRequestMeta meta,
                                                        String requestPath) {
        verifySessionAndPermInTx(actor, course, action, requiredPermission, meta, requestPath);
        if (actorMember == null
                || !CourseMemberStatus.ACTIVE.name().equals(actorMember.getMemberStatus())
                || !CourseMemberRole.TEACHER.name().equals(actorMember.getMemberRole())) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), action,
                    CourseAccessService.REASON_NOT_MEMBER, meta, requestPath);
        }
        if (!Objects.equals(course.getOwnerUserId(), actorUser.getId())) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), action,
                    CourseAccessService.REASON_OWNER_REQUIRED, meta, requestPath);
        }
    }

    private void verifySessionAndPermInTx(LoginUser actor,
                                          Course course,
                                          String action,
                                          String requiredPermission,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        Long sessionId = actor.getSessionId();
        if (sessionId == null) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), action,
                    CourseAccessService.REASON_SESSION_INVALID, meta, requestPath);
        }
        SysSession session = sysSessionMapper.selectByIdForUpdate(sessionId);
        LocalDateTime nowUtc = nowUtcMicros();
        if (session == null
                || !Objects.equals(actor.getUserId(), session.getUserId())
                || session.getRevokedAt() != null
                || session.getExpiresAt() == null
                || !session.getExpiresAt().isAfter(nowUtc)) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), action,
                    CourseAccessService.REASON_SESSION_INVALID, meta, requestPath);
        }
        List<String> granted = sysPermissionMapper.selectPermissionCodesByUserId(actor.getUserId());
        if (granted == null || !granted.contains(requiredPermission)) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), action,
                    CourseAccessService.REASON_PERMISSION_REVOKED, meta, requestPath);
        }
    }

    private void assertCourseMutableStatus(Course course) {
        CourseStatus status = CourseStatus.fromCode(course.getStatus());
        if (status == null || !MUTABLE_STATUSES.contains(status)) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }
    }

    private boolean isEligibleWebTeacherActor(LoginUser actor, SysUser user) {
        if (actor == null || user == null || Boolean.TRUE.equals(user.getDeleted())) {
            return false;
        }
        return ClientType.WEB.getCode().equals(actor.getClientType())
                && UserType.TEACHER.getCode().equals(actor.getUserType())
                && UserType.TEACHER.getCode().equals(user.getUserType())
                && UserStatus.ENABLED.getCode().equals(user.getStatus());
    }

    private boolean isEligibleEnabledTeacher(SysUser user) {
        return user != null
                && !Boolean.TRUE.equals(user.getDeleted())
                && UserType.TEACHER.getCode().equals(user.getUserType())
                && UserStatus.ENABLED.getCode().equals(user.getStatus());
    }

    private void insertEvent(Long courseId,
                             Long userId,
                             Long actorUserId,
                             String operationId,
                             CourseMemberEventType eventType,
                             String beforeStatus,
                             String afterStatus,
                             CourseMemberEventSource source,
                             String reason,
                             LocalDateTime occurredAt) {
        CourseMemberEvent event = new CourseMemberEvent();
        event.setCourseId(courseId);
        event.setUserId(userId);
        event.setActorUserId(actorUserId);
        event.setOperationId(operationId);
        event.setEventType(eventType.name());
        event.setBeforeStatus(beforeStatus);
        event.setAfterStatus(afterStatus);
        event.setSource(source.name());
        event.setReason(reason);
        event.setOccurredAt(occurredAt);
        courseMemberEventMapper.insertEvent(event);
    }

    private void recordLookupDenied(LoginUser actor,
                                    Course course,
                                    Long targetUserId,
                                    String reasonCode,
                                    HttpRequestMeta meta,
                                    String requestPath) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(course.getId()));
        detail.put("courseNo", course.getCourseNo());
        detail.put("action", "LOOKUP_TEACHER");
        detail.put("reason", reasonCode);
        detail.put("memberRole", CourseMemberRole.TEACHER.name());
        if (requestPath != null) {
            detail.put("path", requestPath);
        }
        auditLogService.recordIndependent(
                AuditEventType.COURSE_MEMBER_LOOKUP_DENIED,
                actor.getUserId(),
                targetUserId,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                false,
                reasonCode,
                detail
        );
    }

    private Map<String, Object> baseAuditDetail(Course course, String action, String operationId) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(course.getId()));
        detail.put("courseNo", course.getCourseNo());
        detail.put("action", action);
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

    private String normalizeOptionalStatus(String raw) {
        String trimmed = CourseRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        for (CourseMemberStatus status : CourseMemberStatus.values()) {
            if (status.name().equals(upper)) {
                return upper;
            }
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "成员状态筛选参数不正确");
    }

    private String normalizeOptionalMemberRole(String raw) {
        String trimmed = CourseRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        for (CourseMemberRole role : CourseMemberRole.values()) {
            if (role.name().equals(upper)) {
                return upper;
            }
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "成员角色筛选参数不正确");
    }

    private String normalizeOptionalEventType(String raw) {
        String trimmed = CourseRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        for (CourseMemberEventType type : CourseMemberEventType.values()) {
            if (type.name().equals(upper)) {
                return upper;
            }
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "成员事件类型筛选参数不正确");
    }

    private TeacherMemberEventItemVO toMemberEventItemVO(TeacherMemberEventRow row) {
        TeacherMemberEventItemVO vo = new TeacherMemberEventItemVO();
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

    private String appendHistory(String existingJson, CourseLifecycleRecordVO record) {
        return CourseTeamSupport.appendHistoryFailClosed(objectMapper, existingJson, record);
    }

    private TeacherMemberItemVO toMemberItemVO(TeacherMemberRow row) {
        TeacherMemberItemVO vo = new TeacherMemberItemVO();
        vo.setUserId(String.valueOf(row.getUserId()));
        vo.setUsername(row.getUsername());
        vo.setRealName(row.getRealName());
        vo.setCollege(row.getCollege());
        vo.setProfessionalTitle(row.getProfessionalTitle());
        vo.setUserStatus(row.getUserStatus());
        vo.setMemberRole(row.getMemberRole());
        vo.setMemberStatus(row.getMemberStatus());
        vo.setOwner(Boolean.TRUE.equals(row.getOwner()));
        vo.setJoinedAt(UtcTimeUtils.formatUtc(row.getJoinedAt()));
        vo.setEndedAt(UtcTimeUtils.formatUtc(row.getEndedAt()));
        vo.setJoinSource(row.getJoinSource());
        return vo;
    }

    private LocalDateTime nowUtcMicros() {
        return CourseTeamSupport.nowUtcMicros(clock);
    }
}
