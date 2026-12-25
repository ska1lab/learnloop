package cn.learnloop.system.course.service.mobile;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMemberEvent;
import cn.learnloop.system.course.domain.enums.CourseMemberEventSource;
import cn.learnloop.system.course.domain.enums.CourseMemberEventType;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.mobile.MobileCourseCardVO;
import cn.learnloop.system.course.domain.mobile.MobileCourseDetailVO;
import cn.learnloop.system.course.domain.mobile.MobileCoursePageQueryBO;
import cn.learnloop.system.course.domain.mobile.MobileCourseQueryRow;
import cn.learnloop.system.course.domain.mobile.MobileCourseTeacherRow;
import cn.learnloop.system.course.domain.mobile.MobileCourseTeacherVO;
import cn.learnloop.system.course.domain.vo.CourseOwnerVO;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseStudentMemberMapper;
import cn.learnloop.system.course.mapper.MobileCourseMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import cn.learnloop.system.system.domain.entity.SysUser;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.domain.enums.ClientType;
import cn.learnloop.system.system.domain.enums.UserStatus;
import cn.learnloop.system.system.domain.enums.UserType;
import cn.learnloop.system.system.mapper.SysUserMapper;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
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
import java.util.UUID;

/**
 * Mobile 学生端课程服务实现（Issue #73）。
 * <p>筹备中课程对学生严格不可见：访问或退课均返回 403 并独立记录 {@code COURSE_ACCESS_DENIED}，不泄露存在性。</p>
 * <p>课程详情仅返回教师团队，严禁返回其他学生名单。主动退课与 {@code sys_audit_outbox} 同事务提交。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MobileCourseServiceImpl implements IMobileCourseService {

    private static final int OUTBOX_FLUSH_BATCH_SIZE = 10;

    private final MobileCourseMapper mobileCourseMapper;
    private final CourseStudentMemberMapper studentMemberMapper;
    private final CourseMemberEventMapper courseMemberEventMapper;
    private final SysUserMapper sysUserMapper;
    private final CourseAccessService courseAccessService;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public PageResult<MobileCourseCardVO> pageMyCourses(LoginUser actor,
                                                        MobileCoursePageQueryBO query,
                                                        HttpRequestMeta meta,
                                                        String requestPath) {
        requireEnabledStudent(actor, "LIST_MY_COURSES", meta, requestPath);
        if (query == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "查询参数不能为空");
        }
        String status = normalizeStudentVisibleStatus(query.getStatus());

        long total = mobileCourseMapper.countMobileCourses(actor.getUserId(), status);
        if (total == 0L) {
            return PageResult.empty(0L);
        }
        long offset = (long) (query.getPageNo() - 1) * query.getPageSize();
        List<MobileCourseQueryRow> rows = mobileCourseMapper.selectMobileCoursePage(
                actor.getUserId(), status, offset, query.getPageSize());
        List<MobileCourseCardVO> list = new ArrayList<>(rows.size());
        for (MobileCourseQueryRow row : rows) {
            list.add(toCardVO(row));
        }
        return new PageResult<>(list, total);
    }

    @Override
    public MobileCourseDetailVO getMyCourseDetail(LoginUser actor,
                                                  Long courseId,
                                                  HttpRequestMeta meta,
                                                  String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.STUDENT, false, null, "QUERY_MY_COURSE");
        CourseAccessContext ctx = courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);

        // 筹备中课程对学生不可见：统一返回 403 且记录 COURSE_ACCESS_DENIED，不返回 200002 泄露存在性。
        if (CourseStatus.PREPARING.name().equals(ctx.course().getStatus())) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, ctx.course().getCourseNo(), "QUERY_MY_COURSE",
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }

        MobileCourseQueryRow row = mobileCourseMapper.selectMobileCourseDetailRow(courseId, actor.getUserId());
        if (row == null) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, ctx.course().getCourseNo(), "QUERY_MY_COURSE",
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        List<MobileCourseTeacherRow> teacherRows = mobileCourseMapper.selectCourseTeachers(courseId);
        return toDetailVO(row, teacherRows);
    }

    @Override
    public void leaveCourse(LoginUser actor,
                            Long courseId,
                            HttpRequestMeta meta,
                            String requestPath) {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            tx.executeWithoutResult(status -> leaveCourseInTx(actor, courseId, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private void leaveCourseInTx(LoginUser actor,
                                 Long courseId,
                                 HttpRequestMeta meta,
                                 String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.STUDENT, false, null, "LEAVE_COURSE");
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:member:leave", meta, requestPath);
        Course course = ctx.course();

        if (CourseStatus.PREPARING.name().equals(course.getStatus())) {
            throw new CourseAccessDeniedInTxException(
                    actor.getUserId(),
                    actor.getSessionId(),
                    actor.getClientType(),
                    meta != null ? meta.clientIp() : null,
                    courseId,
                    course.getCourseNo(),
                    "LEAVE_COURSE",
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE,
                    requestPath,
                    null
            );
        }
        if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED, "已归档课程只读，不能退课");
        }

        LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
        int updated = studentMemberMapper.updateStudentMemberStatus(
                courseId, actor.getUserId(), CourseMemberStatus.ACTIVE.name(), CourseMemberStatus.LEFT.name(), nowUtc);
        if (updated != 1) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_MEMBER_CONDITION_NOT_MET, "当前成员状态不允许退课");
        }

        String operationId = UUID.randomUUID().toString();
        CourseMemberEvent event = new CourseMemberEvent();
        event.setCourseId(courseId);
        event.setUserId(actor.getUserId());
        event.setActorUserId(actor.getUserId());
        event.setOperationId(operationId);
        event.setEventType(CourseMemberEventType.STUDENT_LEFT.name());
        event.setBeforeStatus(CourseMemberStatus.ACTIVE.name());
        event.setAfterStatus(CourseMemberStatus.LEFT.name());
        event.setSource(CourseMemberEventSource.SELF_LEAVE.name());
        event.setOccurredAt(nowUtc);
        courseMemberEventMapper.insertEvent(event);

        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(courseId));
        detail.put("courseNo", course.getCourseNo());
        detail.put("memberRole", CourseMemberRole.STUDENT.name());
        detail.put("action", CourseMemberEventType.STUDENT_LEFT.name());
        detail.put("oldStatus", CourseMemberStatus.ACTIVE.name());
        detail.put("newStatus", CourseMemberStatus.LEFT.name());
        detail.put("operationId", operationId);

        // 紧急收权与 sys_audit_outbox 同事务提交。
        auditLogService.enqueueOutboxInCurrentTx(
                AuditEventType.COURSE_STUDENT_LEFT,
                actor.getUserId(),
                actor.getUserId(),
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );
        auditLogService.scheduleOutboxFlushAfterCommit(OUTBOX_FLUSH_BATCH_SIZE);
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
            log.error("[mobile-course][db error err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
        boolean eligible = user != null
                && !Boolean.TRUE.equals(user.getDeleted())
                && UserStatus.ENABLED.getCode().equals(user.getStatus())
                && Objects.equals(actor.getUserType(), user.getUserType())
                && UserType.STUDENT.getCode().equals(user.getUserType())
                && ClientType.MOBILE.getCode().equals(actor.getClientType());
        if (!eligible) {
            courseAccessService.recordAccessDenied(actor, null, null, action,
                    CourseAccessService.REASON_USER_NOT_ELIGIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private static String normalizeStudentVisibleStatus(String raw) {
        String trimmed = CourseRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        String upper = trimmed.toUpperCase(Locale.ROOT);
        if (CourseStatus.ONGOING.name().equals(upper) || CourseStatus.ARCHIVED.name().equals(upper)) {
            return upper;
        }
        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "课程状态筛选仅支持 ONGOING 或 ARCHIVED");
    }

    private static MobileCourseCardVO toCardVO(MobileCourseQueryRow row) {
        MobileCourseCardVO vo = new MobileCourseCardVO();
        vo.setId(String.valueOf(row.getId()));
        vo.setCourseNo(row.getCourseNo());
        vo.setName(row.getName());
        vo.setClassName(row.getClassName());
        vo.setAcademicYear(row.getAcademicYear());
        vo.setTerm(row.getTerm());
        vo.setCoverKey(row.getCoverKey());
        vo.setStartDate(row.getStartDate() != null ? row.getStartDate().toString() : null);
        vo.setEndDate(row.getEndDate() != null ? row.getEndDate().toString() : null);
        vo.setStatus(row.getStatus());
        vo.setOwner(new CourseOwnerVO(
                String.valueOf(row.getOwnerUserId()),
                row.getOwnerRealName(),
                row.getOwnerUsername()
        ));
        vo.setJoinedAt(UtcTimeUtils.formatUtc(row.getJoinedAt()));
        vo.setUpdateTime(UtcTimeUtils.formatUtc(row.getUpdateTime()));
        return vo;
    }

    private static MobileCourseDetailVO toDetailVO(MobileCourseQueryRow row, List<MobileCourseTeacherRow> teacherRows) {
        MobileCourseDetailVO vo = new MobileCourseDetailVO();
        vo.setId(String.valueOf(row.getId()));
        vo.setCourseNo(row.getCourseNo());
        vo.setName(row.getName());
        vo.setClassName(row.getClassName());
        vo.setAcademicYear(row.getAcademicYear());
        vo.setTerm(row.getTerm());
        vo.setCoverKey(row.getCoverKey());
        vo.setDescription(row.getDescription());
        vo.setObjective(row.getObjective());
        vo.setStartDate(row.getStartDate() != null ? row.getStartDate().toString() : null);
        vo.setEndDate(row.getEndDate() != null ? row.getEndDate().toString() : null);
        vo.setStatus(row.getStatus());
        vo.setOpenedAt(UtcTimeUtils.formatUtc(row.getOpenedAt()));
        vo.setArchivedAt(UtcTimeUtils.formatUtc(row.getArchivedAt()));
        vo.setOwner(new CourseOwnerVO(
                String.valueOf(row.getOwnerUserId()),
                row.getOwnerRealName(),
                row.getOwnerUsername()
        ));
        List<MobileCourseTeacherVO> teachers = new ArrayList<>();
        if (teacherRows != null) {
            for (MobileCourseTeacherRow tr : teacherRows) {
                teachers.add(new MobileCourseTeacherVO(
                        String.valueOf(tr.getUserId()),
                        tr.getUsername(),
                        tr.getRealName(),
                        tr.getCollege(),
                        tr.getProfessionalTitle(),
                        Objects.equals(tr.getOwnerUserId(), tr.getUserId())
                ));
            }
        }
        vo.setTeachers(teachers);
        vo.setJoinedAt(UtcTimeUtils.formatUtc(row.getJoinedAt()));
        boolean ongoing = CourseStatus.ONGOING.name().equals(row.getStatus());
        vo.setCanLeave(ongoing);
        vo.setReadOnly(!ongoing);
        vo.setUpdateTime(UtcTimeUtils.formatUtc(row.getUpdateTime()));
        return vo;
    }
}
