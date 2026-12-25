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
import cn.learnloop.system.course.domain.team.bo.HandoverLookupBO;
import cn.learnloop.system.course.domain.team.bo.HandoverPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.HandoverTransferBO;
import cn.learnloop.system.course.domain.team.vo.CourseHandoverResultVO;
import cn.learnloop.system.course.domain.team.vo.HandoverTargetLookupVO;
import cn.learnloop.system.course.domain.team.vo.PendingHandoverCourseRow;
import cn.learnloop.system.course.domain.team.vo.PendingHandoverCourseVO;
import cn.learnloop.system.course.domain.team.vo.TeacherAccountLookupRow;
import cn.learnloop.system.course.domain.vo.CourseLifecycleRecordVO;
import cn.learnloop.system.course.mapper.CourseHandoverMapper;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.mapper.CourseTeacherTeamMapper;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import cn.learnloop.system.system.domain.entity.SysSession;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.enums.RoleCode;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
import cn.learnloop.system.system.mapper.SysRoleMapper;
import cn.learnloop.system.system.mapper.SysSessionMapper;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.user.ManagementScopeGuard;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 独立管理员课程负责人异常交接服务实现（#72）。
 * <p>严禁兼管教师或普通教师调用；交接保持原课程状态（含 ARCHIVED）不变，原负责人转为禁用协作教师，
 * 管理员不因此获得课程成员资格或任何教学数据访问权。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseHandoverServiceImpl implements ICourseHandoverService {

    private static final TypeReference<List<CourseLifecycleRecordVO>> HISTORY_LIST_TYPE = new TypeReference<>() {
    };

    private final CourseHandoverMapper handoverMapper;
    private final CourseTeacherTeamMapper teamMapper;
    private final CourseMemberMapper courseMemberMapper;
    private final CourseMemberEventMapper courseMemberEventMapper;
    private final SysUserMapper sysUserMapper;
    private final SysRoleMapper sysRoleMapper;
    private final SysSessionMapper sysSessionMapper;
    private final SysPermissionMapper sysPermissionMapper;
    private final ManagementScopeGuard managementScopeGuard;
    private final CourseTeacherLookupRateLimiter rateLimiter;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    @Override
    public PageResult<PendingHandoverCourseVO> pagePendingHandovers(LoginUser actor,
                                                                    HandoverPageQueryBO query,
                                                                    HttpRequestMeta meta,
                                                                    String requestPath) {
        requireIndependentAdmin(actor, null, meta, requestPath);

        HandoverPageQueryBO effectiveQuery = query != null ? query : new HandoverPageQueryBO();
        String keywordPattern = CourseRules.escapeLikePattern(effectiveQuery.getKeyword());
        try {
            long total = handoverMapper.countPendingHandovers(keywordPattern);
            if (total == 0L) {
                return PageResult.empty(0L);
            }
            long offset = (long) (effectiveQuery.getPageNo() - 1) * effectiveQuery.getPageSize();
            List<PendingHandoverCourseRow> rows = handoverMapper.selectPendingHandoverPage(
                    keywordPattern, offset, effectiveQuery.getPageSize());
            List<PendingHandoverCourseVO> list = new ArrayList<>(rows.size());
            for (PendingHandoverCourseRow row : rows) {
                list.add(toPendingVO(row));
            }
            return new PageResult<>(list, total);
        } catch (DataAccessException ex) {
            log.error("[course-handover][db error on pagePendingHandovers err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public HandoverTargetLookupVO lookupHandoverTarget(LoginUser actor,
                                                       Long courseId,
                                                       HandoverLookupBO bo,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        if (courseId == null || courseId <= 0 || bo == null || bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求参数不正确");
        }
        String username = CourseTeamRules.trimUsername(bo.getUsername());
        if (username == null || username.length() > CourseTeamRules.MAX_USERNAME_LENGTH) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请输入完整工号");
        }
        requireIndependentAdmin(actor, null, meta, requestPath);

        PendingHandoverCourseRow pending;
        try {
            pending = handoverMapper.selectPendingHandoverByIdFresh(courseId);
        } catch (DataAccessException ex) {
            log.error("[course-handover][db error on lookupPending courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (pending == null) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_HANDOVER_CONDITION_CHANGED);
        }

        // Redis 限流（fail-closed：超限 429，Redis 故障 503）
        rateLimiter.consumeHandoverLookup(actor.getUserId(), meta != null ? meta.clientIp() : null);

        TeacherAccountLookupRow target;
        CourseMember existingMember;
        String dupStatus;
        try {
            target = teamMapper.selectAccountByExactUsername(username);
            if (target == null || Boolean.TRUE.equals(target.getDeleted())) {
                recordLookupDenied(actor, pending, null, "TEACHER_NOT_FOUND", meta, requestPath);
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET, "未找到匹配的教师账号");
            }
            if (!UserType.TEACHER.getCode().equals(target.getUserType())) {
                recordLookupDenied(actor, pending, target.getUserId(), "TARGET_ROLE_MISMATCH", meta, requestPath);
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET, "目标账号不是教师身份");
            }
            if (!UserStatus.ENABLED.getCode().equals(target.getUserStatus())) {
                recordLookupDenied(actor, pending, target.getUserId(), "TARGET_USER_DISABLED", meta, requestPath);
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET, "目标教师账号已禁用");
            }
            if (Objects.equals(pending.getOwnerUserId(), target.getUserId())) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET, "不能交接给原负责人");
            }
            existingMember = courseMemberMapper.selectMember(courseId, target.getUserId());
            dupStatus = teamMapper.selectDuplicateOfferingStatus(
                    target.getUserId(), pending.getAcademicYear(), pending.getTerm(),
                    pending.getName(), pending.getClassName(), courseId);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[course-handover][db error on lookupHandoverTarget courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }

        boolean alreadyCollaborator = existingMember != null
                && CourseMemberRole.TEACHER.name().equals(existingMember.getMemberRole())
                && CourseMemberStatus.ACTIVE.name().equals(existingMember.getMemberStatus());

        HandoverTargetLookupVO vo = new HandoverTargetLookupVO();
        vo.setUserId(String.valueOf(target.getUserId()));
        vo.setUsername(target.getUsername());
        vo.setRealName(target.getRealName());
        vo.setCollege(target.getCollege());
        vo.setProfessionalTitle(target.getProfessionalTitle());
        vo.setAlreadyCollaborator(alreadyCollaborator);
        vo.setDuplicateOfferingConflict(dupStatus != null);
        return vo;
    }

    @Override
    public CourseHandoverResultVO executeHandover(LoginUser actor,
                                                  Long courseId,
                                                  HandoverTransferBO bo,
                                                  HttpRequestMeta meta,
                                                  String requestPath) {
        if (courseId == null || courseId <= 0 || bo == null || bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求参数不正确");
        }
        Long targetUserId = CourseTeamRules.parsePositiveUserId(bo.getTargetUserId());
        String reason = CourseTeamRules.normalizeHandoverReason(bo.getReason());
        if (targetUserId == null || bo.getVersion() == null || bo.getVersion() < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "交接参数不正确");
        }
        if (reason == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "交接原因长度须为 5 到 500 个字符");
        }
        requireIndependentAdmin(actor, targetUserId, meta, requestPath);

        Long preOwnerId;
        try {
            preOwnerId = handoverMapper.selectActiveCourseOwnerId(courseId);
        } catch (DataAccessException ex) {
            log.error("[course-handover][db error on pre-read owner courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (preOwnerId == null) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_HANDOVER_CONDITION_CHANGED);
        }

        Long actorId = actor.getUserId();
        Integer expectedVersion = bo.getVersion();
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                // 全局锁序：sys_user (asc) -> course -> course_member (asc) -> sys_session
                Map<Long, SysUser> lockedUsers = new HashMap<>(3);
                for (Long uid : CourseTeamRules.sortedUniqueLockIds(actorId, preOwnerId, targetUserId)) {
                    lockedUsers.put(uid, sysUserMapper.selectByIdForUpdate(uid));
                }

                SysUser actorUser = lockedUsers.get(actorId);
                if (!isActiveIndependentAdmin(actor, actorUser)) {
                    throw new ScopeDeniedInTxException(actorId, targetUserId, "ADMIN_ACTOR_INVALID");
                }
                List<String> freshRoles = sysRoleMapper.selectRoleCodesByUserIdFresh(actorId);
                List<String> freshPerms = sysPermissionMapper.selectPermissionCodesByUserId(actorId);
                if (freshRoles == null || !freshRoles.contains(RoleCode.ADMIN.getCode())
                        || freshPerms == null || !freshPerms.contains("system:course-handover:transfer")) {
                    throw new ScopeDeniedInTxException(actorId, targetUserId, "ADMIN_PERM_REVOKED");
                }

                Course course = teamMapper.selectActiveCourseByIdForUpdate(courseId);
                if (course == null || !Objects.equals(course.getOwnerUserId(), preOwnerId)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_HANDOVER_CONDITION_CHANGED);
                }
                if (!Objects.equals(course.getVersion(), expectedVersion)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                SysUser oldOwner = lockedUsers.get(preOwnerId);
                if (oldOwner == null || Boolean.TRUE.equals(oldOwner.getDeleted())
                        || !UserStatus.DISABLED.getCode().equals(oldOwner.getStatus())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_HANDOVER_CONDITION_CHANGED,
                            "原负责人账号已不再处于禁用状态，请刷新待交接清单");
                }

                if (Objects.equals(preOwnerId, targetUserId)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                            "不能交接给原负责人");
                }
                SysUser targetUser = lockedUsers.get(targetUserId);
                if (targetUser == null || Boolean.TRUE.equals(targetUser.getDeleted())
                        || !UserType.TEACHER.getCode().equals(targetUser.getUserType())
                        || !UserStatus.ENABLED.getCode().equals(targetUser.getStatus())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                            "目标教师账号不存在、身份不匹配或已禁用");
                }

                String dupStatus = teamMapper.selectDuplicateOfferingStatus(
                        targetUserId, course.getAcademicYear(), course.getTerm(),
                        course.getName(), course.getClassName(), course.getId());
                if (dupStatus != null) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_HANDOVER_DUPLICATE_OFFERING);
                }

                Map<Long, CourseMember> lockedMembers = new HashMap<>(2);
                for (Long uid : CourseTeamRules.sortedUniqueLockIds(preOwnerId, targetUserId)) {
                    lockedMembers.put(uid, teamMapper.selectMemberForUpdate(courseId, uid));
                }

                // 锁定并核验当前管理员会话
                Long sessionId = actor.getSessionId();
                SysSession session = sessionId != null ? sysSessionMapper.selectByIdForUpdate(sessionId) : null;
                LocalDateTime nowUtc = nowUtcMicros();
                if (session == null
                        || !Objects.equals(actorId, session.getUserId())
                        || session.getRevokedAt() != null
                        || session.getExpiresAt() == null
                        || !session.getExpiresAt().isAfter(nowUtc)) {
                    throw new ScopeDeniedInTxException(actorId, targetUserId, "ADMIN_SESSION_INVALID");
                }

                CourseMember oldOwnerMember = lockedMembers.get(preOwnerId);
                String oldOwnerMemberStatus = oldOwnerMember != null && oldOwnerMember.getMemberStatus() != null
                        ? oldOwnerMember.getMemberStatus()
                        : CourseMemberStatus.ACTIVE.name();

                CourseMember targetMember = lockedMembers.get(targetUserId);
                String targetBeforeStatus = null;
                if (targetMember != null) {
                    if (!CourseMemberRole.TEACHER.name().equals(targetMember.getMemberRole())) {
                        throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET,
                                "目标账号在本课程中不是教师身份");
                    }
                    targetBeforeStatus = targetMember.getMemberStatus();
                    if (!CourseMemberStatus.ACTIVE.name().equals(targetBeforeStatus)) {
                        int reactivated = teamMapper.reactivateTeacherMember(
                                courseId, targetUserId, nowUtc, CourseMemberJoinSource.ADMIN_HANDOVER.name());
                        if (reactivated != 1) {
                            throw new ServiceException(CourseErrorCodeConstants.COURSE_HANDOVER_CONDITION_CHANGED);
                        }
                    }
                } else {
                    CourseMember newMember = new CourseMember();
                    newMember.setCourseId(courseId);
                    newMember.setUserId(targetUserId);
                    newMember.setMemberRole(CourseMemberRole.TEACHER.name());
                    newMember.setMemberStatus(CourseMemberStatus.ACTIVE.name());
                    newMember.setJoinedAt(nowUtc);
                    newMember.setEndedAt(null);
                    newMember.setJoinSource(CourseMemberJoinSource.ADMIN_HANDOVER.name());
                    courseMemberMapper.insertMember(newMember);
                }

                String operationId = UUID.randomUUID().toString();
                String actorKey = String.valueOf(actorId);
                String updatedHistory = appendHistory(course.getLifecycleHistory(), new CourseLifecycleRecordVO(
                        "HANDOVER",
                        course.getStatus(),
                        course.getStatus(),
                        actorKey,
                        operationId,
                        UtcTimeUtils.formatUtc(nowUtc)
                ));

                // 严格保持 course.status 与 course.archived_at 不变
                int updated = handoverMapper.updateCourseOwnerForHandover(
                        course.getId(), preOwnerId, expectedVersion, targetUserId, updatedHistory, actorKey, nowUtc);
                if (updated != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                // 业务事件记录交接双方及原因（同一 operationId）；原负责人保留在 course_member 作为禁用协作教师
                insertEvent(course.getId(), preOwnerId, actorId, operationId,
                        CourseMemberEventType.OWNER_HANDOVER_OUT,
                        oldOwnerMemberStatus, oldOwnerMemberStatus,
                        reason, nowUtc);
                insertEvent(course.getId(), targetUserId, actorId, operationId,
                        CourseMemberEventType.OWNER_HANDOVER_IN,
                        targetBeforeStatus, CourseMemberStatus.ACTIVE.name(),
                        reason, nowUtc);

                // 安全审计仅写入白名单标识字段，不包含自由文本原因
                Map<String, Object> detail = new LinkedHashMap<>();
                detail.put("courseId", String.valueOf(course.getId()));
                detail.put("courseNo", course.getCourseNo());
                detail.put("action", "HANDOVER");
                detail.put("oldCourseStatus", course.getStatus());
                detail.put("newCourseStatus", course.getStatus());
                detail.put("operationId", operationId);
                auditLogService.recordInCurrentTx(
                        AuditEventType.COURSE_OWNER_HANDOVER,
                        actorId,
                        targetUserId,
                        sessionId,
                        actor.getClientType(),
                        meta != null ? meta.clientIp() : null,
                        true,
                        "ADMIN_HANDOVER",
                        detail
                );

                return new CourseHandoverResultVO(
                        String.valueOf(course.getId()),
                        course.getCourseNo(),
                        course.getStatus(),
                        String.valueOf(preOwnerId),
                        String.valueOf(targetUserId),
                        targetUser.getUsername(),
                        targetUser.getRealName(),
                        expectedVersion + 1,
                        operationId,
                        UtcTimeUtils.formatUtc(nowUtc)
                );
            });
        } catch (ScopeDeniedInTxException ex) {
            throw managementScopeGuard.scopeDenied(actor, ex.targetUserId, meta, requestPath, UserType.TEACHER.getCode());
        } catch (DuplicateKeyException ex) {
            String hint = ex.getMostSpecificCause() != null ? ex.getMostSpecificCause().getMessage() : "";
            if (hint != null && hint.contains("uk_course_owner_offering_active")) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_HANDOVER_DUPLICATE_OFFERING);
            }
            throw ex;
        }
    }

    private void requireIndependentAdmin(LoginUser actor,
                                         Long targetUserId,
                                         HttpRequestMeta meta,
                                         String requestPath) {
        if (actor == null || !ClientType.WEB.getCode().equals(actor.getClientType())) {
            throw managementScopeGuard.scopeDenied(actor, targetUserId, meta, requestPath, null);
        }
        managementScopeGuard.requireIndependentAdminScope(actor, targetUserId, meta, requestPath);
        SysUser user;
        try {
            user = sysUserMapper.selectById(actor.getUserId());
        } catch (DataAccessException ex) {
            log.error("[course-handover][db error on admin check err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        if (!isActiveIndependentAdmin(actor, user)) {
            throw managementScopeGuard.scopeDenied(actor, targetUserId, meta, requestPath, null);
        }
    }

    private boolean isActiveIndependentAdmin(LoginUser actor, SysUser user) {
        return actor != null
                && user != null
                && !Boolean.TRUE.equals(user.getDeleted())
                && ClientType.WEB.getCode().equals(actor.getClientType())
                && UserType.ADMIN.getCode().equals(actor.getUserType())
                && UserType.ADMIN.getCode().equals(user.getUserType())
                && UserStatus.ENABLED.getCode().equals(user.getStatus())
                && actor.getRoles() != null
                && actor.getRoles().contains(RoleCode.ADMIN.getCode());
    }

    private void insertEvent(Long courseId,
                             Long userId,
                             Long actorUserId,
                             String operationId,
                             CourseMemberEventType eventType,
                             String beforeStatus,
                             String afterStatus,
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
        event.setSource(CourseMemberEventSource.ADMIN_HANDOVER.name());
        event.setReason(reason);
        event.setOccurredAt(occurredAt);
        courseMemberEventMapper.insertEvent(event);
    }

    private void recordLookupDenied(LoginUser actor,
                                    PendingHandoverCourseRow pending,
                                    Long targetUserId,
                                    String reasonCode,
                                    HttpRequestMeta meta,
                                    String requestPath) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(pending.getCourseId()));
        detail.put("courseNo", pending.getCourseNo());
        detail.put("action", "HANDOVER_LOOKUP");
        detail.put("reason", reasonCode);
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

    private String appendHistory(String existingJson, CourseLifecycleRecordVO record) {
        List<CourseLifecycleRecordVO> list = new ArrayList<>();
        if (existingJson != null && !existingJson.isBlank()) {
            try {
                List<CourseLifecycleRecordVO> parsed = objectMapper.readValue(existingJson, HISTORY_LIST_TYPE);
                if (parsed != null) {
                    list.addAll(parsed);
                }
            } catch (Exception ex) {
                log.warn("[course-handover][failed to parse lifecycle_history, starting fresh err={}]",
                        ex.getClass().getSimpleName());
            }
        }
        list.add(record);
        return objectMapper.writeValueAsString(list);
    }

    private PendingHandoverCourseVO toPendingVO(PendingHandoverCourseRow row) {
        PendingHandoverCourseVO vo = new PendingHandoverCourseVO();
        vo.setCourseId(String.valueOf(row.getCourseId()));
        vo.setCourseNo(row.getCourseNo());
        vo.setName(row.getName());
        vo.setClassName(row.getClassName());
        vo.setAcademicYear(row.getAcademicYear());
        vo.setTerm(row.getTerm());
        vo.setStatus(row.getStatus());
        vo.setVersion(row.getVersion());
        vo.setOwnerUserId(String.valueOf(row.getOwnerUserId()));
        vo.setOwnerUsername(row.getOwnerUsername());
        vo.setOwnerRealName(row.getOwnerRealName());
        vo.setOwnerStatus(row.getOwnerStatus());
        vo.setArchivedAt(UtcTimeUtils.formatUtc(row.getArchivedAt()));
        return vo;
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    private static final class ScopeDeniedInTxException extends RuntimeException {
        private final Long actorUserId;
        private final Long targetUserId;

        private ScopeDeniedInTxException(Long actorUserId, Long targetUserId, String reason) {
            super(reason);
            this.actorUserId = actorUserId;
            this.targetUserId = targetUserId;
        }
    }
}
