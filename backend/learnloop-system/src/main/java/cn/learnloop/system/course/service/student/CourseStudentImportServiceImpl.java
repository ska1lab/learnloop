package cn.learnloop.system.course.service.student;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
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
import cn.learnloop.system.course.domain.student.CourseStudentImportResultVO;
import cn.learnloop.system.course.domain.student.CourseStudentImportResultVO.RowResult;
import cn.learnloop.system.course.domain.student.StudentLookupCandidateRow;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseStudentMemberMapper;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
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
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

/**
 * 课程学生 XLSX 批量导入服务实现（Issue #73）。
 * <p>文件解析在写事务外完成；事务内严格按 {@code sys_user}（ID 升序）→ {@code course} → {@code course_member}（ID 升序）→ {@code sys_session} 加锁复核。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseStudentImportServiceImpl implements ICourseStudentImportService {

    private final CourseMapper courseMapper;
    private final CourseMemberEventMapper courseMemberEventMapper;
    private final CourseStudentMemberMapper studentMemberMapper;
    private final SysUserMapper sysUserMapper;
    private final SysSessionMapper sysSessionMapper;
    private final SysPermissionMapper sysPermissionMapper;
    private final CourseAccessService courseAccessService;
    private final ICourseTaskAssignmentService taskAssignmentService;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Value("${learnloop.course.student-import.max-file-bytes:5242880}")
    private long maxFileBytes;

    @Value("${learnloop.course.student-import.max-rows:1000}")
    private int maxRows;

    @Value("${learnloop.course.student-import.max-uncompressed-bytes:67108864}")
    private long maxUncompressedBytes;

    @Override
    public void assertCanDownloadTemplate(LoginUser actor,
                                          Long courseId,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "DOWNLOAD_STUDENT_IMPORT_TEMPLATE");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
    }

    @Override
    public CourseStudentImportResultVO importStudents(LoginUser actor,
                                                      Long courseId,
                                                      MultipartFile file,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "IMPORT_STUDENTS");
        var ctx = courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (CourseStatus.ARCHIVED.name().equals(ctx.course().getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }

        // 文件解析与安全检查在写事务外完成，避免长时间占用数据库连接和行锁。
        List<StudentImportWorkbook.ParsedRow> parsedRows = StudentImportWorkbook.read(
                file, maxFileBytes, maxRows, maxUncompressedBytes);

        Set<String> normalizedUsernames = new HashSet<>();
        for (StudentImportWorkbook.ParsedRow row : parsedRows) {
            if (row.formatError() == null && row.username() != null) {
                normalizedUsernames.add(row.username().toLowerCase(Locale.ROOT));
            }
        }

        Set<Long> candidateIdsToLock = new TreeSet<>();
        candidateIdsToLock.add(actor.getUserId());
        if (!normalizedUsernames.isEmpty()) {
            List<StudentLookupCandidateRow> preMatched =
                    studentMemberMapper.selectStudentCandidatesByNormalizedUsernames(normalizedUsernames);
            if (preMatched != null) {
                for (StudentLookupCandidateRow c : preMatched) {
                    if (c.getUserId() != null) {
                        candidateIdsToLock.add(c.getUserId());
                    }
                }
            }
        }

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> importInTx(
                    actor, courseId, parsedRows, normalizedUsernames, candidateIdsToLock, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private CourseStudentImportResultVO importInTx(LoginUser actor,
                                                   Long courseId,
                                                   List<StudentImportWorkbook.ParsedRow> parsedRows,
                                                   Set<String> normalizedUsernames,
                                                   Set<Long> candidateIdsToLock,
                                                   HttpRequestMeta meta,
                                                   String requestPath) {
        Long actorId = actor.getUserId();
        Map<Long, SysUser> lockedUsers = new LinkedHashMap<>();
        for (Long uid : candidateIdsToLock) {
            SysUser u = sysUserMapper.selectByIdForUpdate(uid);
            if (u != null) {
                lockedUsers.put(uid, u);
            }
        }
        SysUser actorUser = lockedUsers.get(actorId);
        if (actorUser == null
                || Boolean.TRUE.equals(actorUser.getDeleted())
                || !UserStatus.ENABLED.getCode().equals(actorUser.getStatus())
                || !Objects.equals(actor.getUserType(), actorUser.getUserType())
                || !UserType.TEACHER.getCode().equals(actorUser.getUserType())
                || !ClientType.WEB.getCode().equals(actor.getClientType())) {
            throw deniedInTx(actor, courseId, null, CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath);
        }

        Course course = courseMapper.selectActiveByIdForUpdate(courseId);
        if (course == null) {
            throw deniedInTx(actor, courseId, null, CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath);
        }

        List<CourseMember> memberList = studentMemberMapper.selectMembersByCourseAndUserIdsForUpdate(
                courseId, candidateIdsToLock);
        Map<Long, CourseMember> lockedMembers = new HashMap<>();
        if (memberList != null) {
            for (CourseMember member : memberList) {
                lockedMembers.put(member.getUserId(), member);
            }
        }

        verifyActorSessionPermissionAndMember(actor, course, lockedMembers.get(actorId), meta, requestPath);

        if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }

        // 持锁后以 flushCache=true 重读最新用户名与身份，防止并发改学号/禁用漏检。
        Map<String, StudentLookupCandidateRow> candidatesByNorm = new HashMap<>();
        if (!normalizedUsernames.isEmpty()) {
            List<StudentLookupCandidateRow> freshCandidates =
                    studentMemberMapper.selectStudentCandidatesByNormalizedUsernames(normalizedUsernames);
            if (freshCandidates != null) {
                for (StudentLookupCandidateRow c : freshCandidates) {
                    if (c.getUsername() != null) {
                        candidatesByNorm.put(c.getUsername().strip().toLowerCase(Locale.ROOT), c);
                    }
                }
            }
        }

        LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
        String operationId = UUID.randomUUID().toString();
        Set<String> seenUsernames = new HashSet<>();
        List<RowResult> nonSuccessRows = new ArrayList<>();
        int successCount = 0;
        int skippedCount = 0;
        int failedCount = 0;
        List<Long> newlyAddedStudentIds = new ArrayList<>();
        List<Long> rejoinedStudentIds = new ArrayList<>();

        for (StudentImportWorkbook.ParsedRow row : parsedRows) {
            if (row.formatError() != null) {
                failedCount++;
                nonSuccessRows.add(new RowResult(row.rowNumber(), row.username(), "FAILED", "INVALID_ROW_FORMAT", row.formatError()));
                continue;
            }
            String norm = row.username().toLowerCase(Locale.ROOT);
            if (!seenUsernames.add(norm)) {
                skippedCount++;
                nonSuccessRows.add(new RowResult(row.rowNumber(), row.username(), "SKIPPED", "DUPLICATE_IN_FILE", "文件内学号重复，已跳过"));
                continue;
            }
            StudentLookupCandidateRow candidate = candidatesByNorm.get(norm);
            if (candidate == null || Boolean.TRUE.equals(candidate.getDeleted())) {
                failedCount++;
                nonSuccessRows.add(new RowResult(row.rowNumber(), row.username(), "FAILED", "USER_NOT_FOUND", "学号对应的账号不存在"));
                continue;
            }
            SysUser lockedUser = lockedUsers.get(candidate.getUserId());
            if (lockedUser == null) {
                failedCount++;
                nonSuccessRows.add(new RowResult(row.rowNumber(), row.username(), "FAILED", "ACCOUNT_CHANGED", "账号信息发生并发变更，请重新导入核对"));
                continue;
            }
            if (!UserType.STUDENT.getCode().equals(lockedUser.getUserType())) {
                failedCount++;
                nonSuccessRows.add(new RowResult(row.rowNumber(), row.username(), "FAILED", "USER_NOT_STUDENT", "目标账号不是学生身份"));
                continue;
            }
            if (!UserStatus.ENABLED.getCode().equals(lockedUser.getStatus())) {
                failedCount++;
                nonSuccessRows.add(new RowResult(row.rowNumber(), row.username(), "FAILED", "USER_DISABLED", "学生账号已禁用，无法导入"));
                continue;
            }
            if (row.realName() != null && !row.realName().isEmpty()) {
                String expectedName = lockedUser.getRealName() == null ? "" : lockedUser.getRealName().strip();
                if (!row.realName().strip().equals(expectedName)) {
                    failedCount++;
                    nonSuccessRows.add(new RowResult(row.rowNumber(), row.username(), "FAILED", "NAME_MISMATCH", "姓名与平台学生档案不一致"));
                    continue;
                }
            }

            CourseMember existing = lockedMembers.get(lockedUser.getId());
            if (existing != null) {
                if (!CourseMemberRole.STUDENT.name().equals(existing.getMemberRole())) {
                    failedCount++;
                    nonSuccessRows.add(new RowResult(row.rowNumber(), row.username(), "FAILED", "ROLE_CONFLICT", "该账号已以非学生身份存在于本课程"));
                    continue;
                }
                if (CourseMemberStatus.ACTIVE.name().equals(existing.getMemberStatus())) {
                    skippedCount++;
                    nonSuccessRows.add(new RowResult(row.rowNumber(), row.username(), "SKIPPED", "ALREADY_ACTIVE", "该学生已在课程中，已跳过"));
                    continue;
                }
                if (CourseMemberStatus.REMOVED.name().equals(existing.getMemberStatus())) {
                    skippedCount++;
                    nonSuccessRows.add(new RowResult(row.rowNumber(), row.username(), "SKIPPED", "PREVIOUSLY_REMOVED", "此前由教师移除，请通过单个添加明确恢复"));
                    continue;
                }
            }

            String beforeStatus = existing != null ? existing.getMemberStatus() : null;
            studentMemberMapper.upsertStudentMemberActive(
                    courseId, lockedUser.getId(), nowUtc, CourseMemberJoinSource.STUDENT_IMPORT.name());

            CourseMemberEvent event = new CourseMemberEvent();
            event.setCourseId(courseId);
            event.setUserId(lockedUser.getId());
            event.setActorUserId(actorId);
            event.setOperationId(operationId);
            event.setEventType(CourseMemberEventType.STUDENT_IMPORTED.name());
            event.setBeforeStatus(beforeStatus);
            event.setAfterStatus(CourseMemberStatus.ACTIVE.name());
            event.setSource(CourseMemberEventSource.STUDENT_IMPORT.name());
            event.setOccurredAt(nowUtc);
            courseMemberEventMapper.insertEvent(event);

            CourseMember updatedState = new CourseMember();
            updatedState.setCourseId(courseId);
            updatedState.setUserId(lockedUser.getId());
            updatedState.setMemberRole(CourseMemberRole.STUDENT.name());
            updatedState.setMemberStatus(CourseMemberStatus.ACTIVE.name());
            lockedMembers.put(lockedUser.getId(), updatedState);

            if (beforeStatus == null) {
                newlyAddedStudentIds.add(lockedUser.getId());
            } else {
                rejoinedStudentIds.add(lockedUser.getId());
            }
            successCount++;
        }

        if (!newlyAddedStudentIds.isEmpty()) {
            taskAssignmentService.backfillMissingForStudentsInTx(
                    course, newlyAddedStudentIds, nowUtc, TaskAssignmentSource.STUDENT_IMPORT);
        }
        if (!rejoinedStudentIds.isEmpty()) {
            taskAssignmentService.backfillMissingForStudentsInTx(
                    course, rejoinedStudentIds, nowUtc, TaskAssignmentSource.STUDENT_REJOIN);
        }

        int total = parsedRows.size();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(courseId));
        detail.put("courseNo", course.getCourseNo());
        detail.put("memberRole", CourseMemberRole.STUDENT.name());
        detail.put("total", total);
        detail.put("successCount", successCount);
        detail.put("skippedCount", skippedCount);
        detail.put("failedCount", failedCount);
        detail.put("operationId", operationId);
        auditLogService.recordInCurrentTx(
                AuditEventType.COURSE_STUDENT_IMPORTED,
                actorId,
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );

        return new CourseStudentImportResultVO(total, successCount, skippedCount, failedCount, nonSuccessRows);
    }

    private void verifyActorSessionPermissionAndMember(LoginUser actor,
                                                       Course course,
                                                       CourseMember actorMember,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        Long sessionId = actor.getSessionId();
        if (sessionId == null) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), CourseAccessService.REASON_SESSION_INVALID, meta, requestPath);
        }
        SysSession session = sysSessionMapper.selectByIdForUpdate(sessionId);
        LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
        if (session == null
                || !Objects.equals(actor.getUserId(), session.getUserId())
                || session.getRevokedAt() != null
                || session.getExpiresAt() == null
                || !session.getExpiresAt().isAfter(nowUtc)) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), CourseAccessService.REASON_SESSION_INVALID, meta, requestPath);
        }
        List<String> perms = sysPermissionMapper.selectPermissionCodesByUserId(actor.getUserId());
        if (perms == null || !perms.contains("course:member:import")) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), CourseAccessService.REASON_PERMISSION_REVOKED, meta, requestPath);
        }
        if (actorMember == null || !CourseMemberStatus.ACTIVE.name().equals(actorMember.getMemberStatus())) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), CourseAccessService.REASON_NOT_MEMBER, meta, requestPath);
        }
        if (!CourseMemberRole.TEACHER.name().equals(actorMember.getMemberRole())) {
            throw deniedInTx(actor, course.getId(), course.getCourseNo(), CourseAccessService.REASON_ROLE_MISMATCH, meta, requestPath);
        }
    }

    private CourseAccessDeniedInTxException deniedInTx(LoginUser actor,
                                                       Long courseId,
                                                       String courseNo,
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
                "IMPORT_STUDENTS",
                reason,
                requestPath,
                null
        );
    }
}
