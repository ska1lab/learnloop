package cn.learnloop.system.course.service.lifecycle;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.bo.CoursePageFilter;
import cn.learnloop.system.course.domain.bo.CoursePageQueryBO;
import cn.learnloop.system.course.domain.bo.CourseVersionBO;
import cn.learnloop.system.course.domain.bo.CreateCourseBO;
import cn.learnloop.system.course.domain.bo.UpdateCourseBO;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseMember;
import cn.learnloop.system.course.domain.entity.CourseMemberEvent;
import cn.learnloop.system.course.domain.enums.CourseCoverKey;
import cn.learnloop.system.course.domain.enums.CourseMemberEventSource;
import cn.learnloop.system.course.domain.enums.CourseMemberEventType;
import cn.learnloop.system.course.domain.enums.CourseMemberJoinSource;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseMemberStatus;
import cn.learnloop.system.course.domain.enums.CourseRoleFilter;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.CourseTerm;
import cn.learnloop.system.course.domain.vo.CourseCardVO;
import cn.learnloop.system.course.domain.vo.CourseDetailVO;
import cn.learnloop.system.course.domain.vo.CourseLifecycleRecordVO;
import cn.learnloop.system.course.domain.vo.CourseOwnerVO;
import cn.learnloop.system.course.domain.vo.CourseQueryRow;
import cn.learnloop.system.course.domain.vo.CourseStatusCountRow;
import cn.learnloop.system.course.domain.vo.TeachingOverviewVO;
import cn.learnloop.system.course.mapper.CourseMapper;
import cn.learnloop.system.course.mapper.CourseMemberEventMapper;
import cn.learnloop.system.course.mapper.CourseMemberMapper;
import cn.learnloop.system.course.mapper.CourseTaskMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.task.CourseTaskRules;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.mapper.SysPermissionMapper;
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
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 课程管理、生命周期与教师工作台服务实现（M2.1）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseServiceImpl implements ICourseService {

    private static final int OVERVIEW_RECENT_LIMIT = 6;
    private static final TypeReference<List<CourseLifecycleRecordVO>> HISTORY_LIST_TYPE = new TypeReference<>() {
    };

    private final CourseMapper courseMapper;
    private final CourseMemberMapper courseMemberMapper;
    private final CourseMemberEventMapper courseMemberEventMapper;
    private final CourseTaskMapper courseTaskMapper;
    private final SysPermissionMapper permissionMapper;
    private final CourseAccessService courseAccessService;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final ObjectMapper objectMapper;
    private final Clock clock;
    private final List<CourseArchiveHook> archiveHooks;
    private final List<CourseDeletableChecker> deletableCheckers;
    private final List<CourseDeletedHook> deletedHooks;

    @Override
    public TeachingOverviewVO getTeachingOverview(LoginUser actor, HttpRequestMeta meta, String requestPath) {
        courseAccessService.requireEnabledTeacherForRead(actor, "VIEW_OVERVIEW", meta, requestPath);
        Long actorId = actor.getUserId();

        List<CourseStatusCountRow> counts = courseMapper.selectOverviewStatusCounts(actorId);
        long ongoing = 0L;
        long preparing = 0L;
        long archived = 0L;
        if (counts != null) {
            for (CourseStatusCountRow row : counts) {
                if (CourseStatus.ONGOING.name().equals(row.getStatus())) {
                    ongoing = row.getCnt();
                } else if (CourseStatus.PREPARING.name().equals(row.getStatus())) {
                    preparing = row.getCnt();
                } else if (CourseStatus.ARCHIVED.name().equals(row.getStatus())) {
                    archived = row.getCnt();
                }
            }
        }

        List<CourseQueryRow> recentRows = courseMapper.selectRecentTeacherCourses(actorId, OVERVIEW_RECENT_LIMIT);
        List<CourseCardVO> recentCards = new ArrayList<>();
        if (recentRows != null) {
            for (CourseQueryRow row : recentRows) {
                CourseCardVO card = new CourseCardVO();
                populateCardFields(card, row, actorId);
                recentCards.add(card);
            }
        }

        long pendingDraftTaskCount = 0L;
        long upcomingDueTaskCount = 0L;
        boolean gradingReady = false;
        Integer pendingGradingCount = null;
        List<TeachingOverviewVO.PendingGradingTask> pendingGradingTasks = List.of();
        List<TeachingOverviewVO.UpcomingArrangement> arrangements = new ArrayList<>();
        try {
            LocalDateTime nowUtc = nowUtcMicros();
            LocalDateTime dueAfterExclusive = nowUtc.minusMinutes(1);
            LocalDateTime windowEnd = nowUtc.plusDays(CourseTaskRules.UPCOMING_WINDOW_DAYS);
            pendingDraftTaskCount = courseTaskMapper.countPendingDraftTasks(actorId);
            upcomingDueTaskCount = courseTaskMapper.countUpcomingDueTasks(actorId, dueAfterExclusive, windowEnd);
            List<String> grantedPermissions = permissionMapper.selectPermissionCodesByUserId(actorId);
            gradingReady = grantedPermissions != null && grantedPermissions.contains("course:task:grade");
            if (gradingReady) {
                List<TeachingOverviewVO.PendingGradingTask> rows =
                        courseTaskMapper.selectPendingGradingTasks(actorId);
                if (rows != null) {
                    pendingGradingTasks = rows;
                }
                int total = 0;
                for (TeachingOverviewVO.PendingGradingTask row : pendingGradingTasks) {
                    total += row.getPendingCount() == null ? 0 : row.getPendingCount();
                }
                pendingGradingCount = total;
            }
            List<TeachingOverviewVO.UpcomingArrangement> dueArrangements =
                    courseTaskMapper.selectUpcomingDueArrangements(
                            actorId, dueAfterExclusive, windowEnd, CourseTaskRules.MAX_OVERVIEW_ARRANGEMENTS);
            if (dueArrangements != null) {
                arrangements.addAll(dueArrangements);
            }
            LocalDate todayBeijing = LocalDate.now(clock.withZone(CourseRules.BEIJING_ZONE));
            List<TeachingOverviewVO.UpcomingArrangement> courseArrangements =
                    courseMapper.selectUpcomingCourseArrangements(
                            actorId,
                            todayBeijing,
                            todayBeijing.plusDays(CourseTaskRules.UPCOMING_WINDOW_DAYS),
                            CourseTaskRules.MAX_OVERVIEW_ARRANGEMENTS
                    );
            if (courseArrangements != null) {
                arrangements.addAll(courseArrangements);
            }
        } catch (DataAccessException ex) {
            log.error("[course][teaching overview aggregate failed actorId={} err={}]", actorId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "教学工作台数据加载失败，请稍后重试");
        }
        arrangements.sort(Comparator.comparing(this::arrangementSortKey));
        if (arrangements.size() > CourseTaskRules.MAX_OVERVIEW_ARRANGEMENTS) {
            arrangements = new ArrayList<>(arrangements.subList(0, CourseTaskRules.MAX_OVERVIEW_ARRANGEMENTS));
        }

        TeachingOverviewVO vo = new TeachingOverviewVO();
        vo.setOngoingCourseCount(ongoing);
        vo.setPreparingCourseCount(preparing);
        vo.setArchivedCourseCount(archived);
        vo.setPendingDraftTaskCount(Math.toIntExact(pendingDraftTaskCount));
        vo.setUpcomingDueTaskCount(Math.toIntExact(upcomingDueTaskCount));
        vo.setPendingGradingCount(pendingGradingCount);
        vo.setPendingGradingTasks(pendingGradingTasks);
        vo.setRecentCourses(recentCards);
        vo.setUpcomingArrangements(arrangements);
        vo.setCapabilities(new TeachingOverviewVO.Capabilities(true, true, gradingReady));
        return vo;
    }

    private LocalDateTime arrangementSortKey(TeachingOverviewVO.UpcomingArrangement arrangement) {
        if ("TASK_DUE".equals(arrangement.getType()) && arrangement.getDueAt() != null) {
            return LocalDateTime.ofInstant(
                    java.time.Instant.parse(arrangement.getDueAt()),
                    CourseRules.BEIJING_ZONE
            );
        }
        if (arrangement.getDate() != null) {
            return LocalDate.parse(arrangement.getDate()).atStartOfDay();
        }
        return LocalDateTime.MAX;
    }

    @Override
    public PageResult<CourseCardVO> pageTeacherCourses(LoginUser actor,
                                                       CoursePageQueryBO query,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        courseAccessService.requireEnabledTeacherForRead(actor, "LIST_COURSES", meta, requestPath);

        CoursePageFilter filter = buildPageFilter(actor.getUserId(), query);
        long total = courseMapper.countTeacherCourses(filter);
        if (total == 0L) {
            return PageResult.empty(0L);
        }

        long offset = (long) (query.getPageNo() - 1) * query.getPageSize();
        List<CourseQueryRow> rows = courseMapper.selectTeacherCoursePage(filter, offset, query.getPageSize());
        List<CourseCardVO> cards = new ArrayList<>(rows.size());
        for (CourseQueryRow row : rows) {
            CourseCardVO card = new CourseCardVO();
            populateCardFields(card, row, actor.getUserId());
            cards.add(card);
        }
        return new PageResult<>(cards, total);
    }

    @Override
    public CourseDetailVO createCourse(LoginUser actor,
                                       CreateCourseBO bo,
                                       String idempotencyKey,
                                       HttpRequestMeta meta,
                                       String requestPath) {
        courseAccessService.requireEnabledTeacherForCreate(actor, meta, requestPath);

        if (idempotencyKey != null && !CourseRules.isValidIdempotencyKey(idempotencyKey)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "Idempotency-Key 格式不正确");
        }
        NormalizedCreateRequest req = validateAndNormalizeCreate(bo);
        String requestHash = CourseRules.computeCreateRequestHash(
                req.name, req.className, req.academicYear, req.term,
                req.description, req.objective, req.coverKey, req.startDate, req.endDate
        );

        Long actorId = actor.getUserId();
        if (idempotencyKey != null) {
            CourseDetailVO replay = tryResolveIdempotencyReplay(actorId, idempotencyKey, requestHash);
            if (replay != null) {
                return replay;
            }
        }

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        for (int attempt = 1; attempt <= CourseRules.MAX_COURSE_NO_ATTEMPTS; attempt++) {
            String courseNo = CourseRules.generateCourseNo(req.academicYear);
            try {
                return tx.execute(status -> createCourseInTx(actor, req, courseNo, idempotencyKey, requestHash, meta, requestPath));
            } catch (CourseAccessDeniedInTxException ex) {
                courseAccessService.recordAccessDenied(ex);
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            } catch (DuplicateKeyException ex) {
                String constraint = extractDuplicateKeyHint(ex);
                if (constraint.contains("uk_course_no")) {
                    if (attempt == CourseRules.MAX_COURSE_NO_ATTEMPTS) {
                        throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "课程编号生成繁忙，请重试");
                    }
                    continue;
                }
                if (idempotencyKey != null && constraint.contains("uk_course_owner_idempotency")) {
                    CourseDetailVO replay = tryResolveIdempotencyReplay(actorId, idempotencyKey, requestHash);
                    if (replay != null) {
                        return replay;
                    }
                }
                if (constraint.contains("uk_course_owner_offering_active")) {
                    throw resolveDuplicateOfferingException(actorId, req.academicYear, req.term, req.name, req.className, null);
                }
                // 兜底复核幂等与重复开课
                if (idempotencyKey != null) {
                    CourseDetailVO replay = tryResolveIdempotencyReplay(actorId, idempotencyKey, requestHash);
                    if (replay != null) {
                        return replay;
                    }
                }
                String dupStatus = courseMapper.selectDuplicateOfferingStatus(
                        actorId, req.academicYear, req.term, req.name, req.className, null);
                if (dupStatus != null) {
                    throw duplicateOfferingExceptionForStatus(dupStatus);
                }
                throw ex;
            }
        }
        throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "课程编号生成繁忙，请重试");
    }

    private CourseDetailVO createCourseInTx(LoginUser actor,
                                            NormalizedCreateRequest req,
                                            String courseNo,
                                            String idempotencyKey,
                                            String requestHash,
                                            HttpRequestMeta meta,
                                            String requestPath) {
        Long actorId = actor.getUserId();
        courseAccessService.lockAndRequireEnabledTeacherForCreateInTx(actor, meta, requestPath);

        if (idempotencyKey != null) {
            Course existingByKey = courseMapper.selectByOwnerAndIdempotencyKey(actorId, idempotencyKey);
            if (existingByKey != null) {
                return toIdempotentReplayVO(existingByKey, requestHash, actorId);
            }
        }

        String dupStatus = courseMapper.selectDuplicateOfferingStatus(
                actorId, req.academicYear, req.term, req.name, req.className, null);
        if (dupStatus != null) {
            throw duplicateOfferingExceptionForStatus(dupStatus);
        }

        LocalDateTime nowUtc = nowUtcMicros();
        String operationId = UUID.randomUUID().toString();
        String actorKey = String.valueOf(actorId);
        List<CourseLifecycleRecordVO> history = List.of(new CourseLifecycleRecordVO(
                "CREATE",
                null,
                CourseStatus.PREPARING.name(),
                actorKey,
                operationId,
                UtcTimeUtils.formatUtc(nowUtc)
        ));

        Course course = new Course();
        course.setCourseNo(courseNo);
        course.setName(req.name);
        course.setClassName(req.className);
        course.setAcademicYear(req.academicYear);
        course.setTerm(req.term);
        course.setDescription(req.description);
        course.setObjective(req.objective);
        course.setCoverKey(req.coverKey);
        course.setStartDate(req.startDate);
        course.setEndDate(req.endDate);
        course.setOwnerUserId(actorId);
        course.setStatus(CourseStatus.PREPARING.name());
        course.setLifecycleHistory(serializeHistory(history));
        course.setVersion(1);
        course.setCreateIdempotencyKey(idempotencyKey);
        course.setCreateRequestHash(idempotencyKey != null ? requestHash : null);
        course.setCreator(actorKey);
        course.setCreateTime(nowUtc);
        course.setUpdater(actorKey);
        course.setUpdateTime(nowUtc);
        courseMapper.insertCourse(course);

        CourseMember ownerMember = new CourseMember();
        ownerMember.setCourseId(course.getId());
        ownerMember.setUserId(actorId);
        ownerMember.setMemberRole(CourseMemberRole.TEACHER.name());
        ownerMember.setMemberStatus(CourseMemberStatus.ACTIVE.name());
        ownerMember.setJoinedAt(nowUtc);
        ownerMember.setJoinSource(CourseMemberJoinSource.COURSE_CREATE.name());
        courseMemberMapper.insertMember(ownerMember);

        CourseMemberEvent initEvent = new CourseMemberEvent();
        initEvent.setCourseId(course.getId());
        initEvent.setUserId(actorId);
        initEvent.setActorUserId(actorId);
        initEvent.setOperationId(operationId);
        initEvent.setEventType(CourseMemberEventType.COURSE_OWNER_INIT.name());
        initEvent.setBeforeStatus(null);
        initEvent.setAfterStatus(CourseMemberStatus.ACTIVE.name());
        initEvent.setSource(CourseMemberEventSource.COURSE_CREATE.name());
        initEvent.setOccurredAt(nowUtc);
        courseMemberEventMapper.insertEvent(initEvent);

        Map<String, Object> detail = buildAuditDetail(
                course.getId(), course.getCourseNo(), "CREATE", null, CourseStatus.PREPARING.name(), operationId);
        auditLogService.recordInCurrentTx(
                AuditEventType.COURSE_CREATED,
                actorId,
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );

        CourseQueryRow row = courseMapper.selectCourseDetailRowById(course.getId(), false);
        return toDetailVO(row, actorId);
    }

    @Override
    public CourseDetailVO getCourseDetail(LoginUser actor,
                                          Long courseId,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "QUERY_COURSE");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        CourseQueryRow row = courseMapper.selectCourseDetailRowById(courseId, false);
        if (row == null) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, null, "QUERY_COURSE", CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        return toDetailVO(row, actor.getUserId());
    }

    @Override
    public CourseDetailVO updateCourse(LoginUser actor,
                                       Long courseId,
                                       UpdateCourseBO bo,
                                       HttpRequestMeta meta,
                                       String requestPath) {
        validateUpdateBO(bo);
        Long actorId = actor != null ? actor.getUserId() : null;
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                CourseAccessRequirement requirement = new CourseAccessRequirement(
                        CourseMemberRole.TEACHER,
                        true,
                        EnumSet.of(CourseStatus.PREPARING, CourseStatus.ONGOING),
                        "UPDATE_COURSE"
                );
                CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                        actor, courseId, requirement, "course:course:update", meta, requestPath);
                Course current = ctx.course();
                if (!Objects.equals(current.getVersion(), bo.getVersion())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                String mergedName = bo.isNamePresent() ? CourseRules.trimToNull(bo.getName()) : current.getName();
                String mergedClassName = bo.isClassNamePresent() ? CourseRules.trimToNull(bo.getClassName()) : current.getClassName();
                Integer mergedAcademicYear = bo.isAcademicYearPresent() ? bo.getAcademicYear() : current.getAcademicYear();
                String mergedTerm = bo.isTermPresent() ? CourseRules.trimToNull(bo.getTerm()) : current.getTerm();
                String mergedDescription = bo.isDescriptionPresent() ? CourseRules.trimToNull(bo.getDescription()) : current.getDescription();
                String mergedObjective = bo.isObjectivePresent() ? CourseRules.trimToNull(bo.getObjective()) : current.getObjective();
                String mergedCoverKey = bo.isCoverKeyPresent()
                        ? CourseCoverKey.resolveOrDefault(bo.getCoverKey())
                        : current.getCoverKey();
                LocalDate mergedStartDate = bo.isStartDatePresent() ? bo.getStartDate() : current.getStartDate();
                LocalDate mergedEndDate = bo.isEndDatePresent() ? bo.getEndDate() : current.getEndDate();

                if (mergedStartDate != null && mergedEndDate != null && mergedStartDate.isAfter(mergedEndDate)) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "开课日期不能晚于结课日期");
                }

                boolean unchanged = Objects.equals(mergedName, current.getName())
                        && Objects.equals(mergedClassName, current.getClassName())
                        && Objects.equals(mergedAcademicYear, current.getAcademicYear())
                        && Objects.equals(mergedTerm, current.getTerm())
                        && Objects.equals(mergedDescription, current.getDescription())
                        && Objects.equals(mergedObjective, current.getObjective())
                        && Objects.equals(mergedCoverKey, current.getCoverKey())
                        && Objects.equals(mergedStartDate, current.getStartDate())
                        && Objects.equals(mergedEndDate, current.getEndDate());
                if (unchanged) {
                    CourseQueryRow row = courseMapper.selectCourseDetailRowById(current.getId(), false);
                    return toDetailVO(row, actorId);
                }

                String dupStatus = courseMapper.selectDuplicateOfferingStatus(
                        current.getOwnerUserId(), mergedAcademicYear, mergedTerm, mergedName, mergedClassName, current.getId());
                if (dupStatus != null) {
                    throw duplicateOfferingExceptionForStatus(dupStatus);
                }

                LocalDateTime nowUtc = nowUtcMicros();
                String operationId = UUID.randomUUID().toString();
                String actorKey = String.valueOf(actorId);
                // lifecycle_history 仅记录低频状态变更（CREATE/OPEN/ARCHIVE/RESTORE/DELETE），常规编辑只写安全审计。
                String preservedHistory = current.getLifecycleHistory() != null ? current.getLifecycleHistory() : "[]";

                int updated = courseMapper.updateCourseBasic(
                        current.getId(),
                        bo.getVersion(),
                        mergedName,
                        mergedClassName,
                        mergedAcademicYear,
                        mergedTerm,
                        mergedDescription,
                        mergedObjective,
                        mergedCoverKey,
                        mergedStartDate,
                        mergedEndDate,
                        preservedHistory,
                        actorKey,
                        nowUtc
                );
                if (updated != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                Map<String, Object> detail = buildAuditDetail(
                        current.getId(), current.getCourseNo(), "UPDATE", current.getStatus(), current.getStatus(), operationId);
                auditLogService.recordInCurrentTx(
                        AuditEventType.COURSE_UPDATED,
                        actorId,
                        null,
                        actor.getSessionId(),
                        actor.getClientType(),
                        meta != null ? meta.clientIp() : null,
                        true,
                        null,
                        detail
                );

                CourseQueryRow row = courseMapper.selectCourseDetailRowById(current.getId(), false);
                return toDetailVO(row, actorId);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            Course current = courseMapper.selectActiveById(courseId);
            if (current == null) {
                courseAccessService.recordAccessDenied(
                        actor, courseId, null, "UPDATE_COURSE", CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath, null);
                throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
            }
            String mergedName = bo.isNamePresent() ? CourseRules.trimToNull(bo.getName()) : current.getName();
            String mergedClassName = bo.isClassNamePresent() ? CourseRules.trimToNull(bo.getClassName()) : current.getClassName();
            Integer mergedAcademicYear = bo.isAcademicYearPresent() ? bo.getAcademicYear() : current.getAcademicYear();
            String mergedTerm = bo.isTermPresent() ? CourseRules.trimToNull(bo.getTerm()) : current.getTerm();
            String dupStatus = courseMapper.selectDuplicateOfferingStatus(
                    current.getOwnerUserId(), mergedAcademicYear, mergedTerm, mergedName, mergedClassName, current.getId());
            if (dupStatus != null) {
                throw duplicateOfferingExceptionForStatus(dupStatus);
            }
            throw ex;
        }
    }

    @Override
    public CourseDetailVO openCourse(LoginUser actor,
                                     Long courseId,
                                     CourseVersionBO bo,
                                     HttpRequestMeta meta,
                                     String requestPath) {
        return transitionStatus(
                actor,
                courseId,
                bo,
                CourseStatus.PREPARING,
                CourseStatus.ONGOING,
                "OPEN",
                AuditEventType.COURSE_OPENED,
                meta,
                requestPath,
                false
        );
    }

    @Override
    public CourseDetailVO archiveCourse(LoginUser actor,
                                        Long courseId,
                                        CourseVersionBO bo,
                                        HttpRequestMeta meta,
                                        String requestPath) {
        return transitionStatus(
                actor,
                courseId,
                bo,
                CourseStatus.ONGOING,
                CourseStatus.ARCHIVED,
                "ARCHIVE",
                AuditEventType.COURSE_ARCHIVED,
                meta,
                requestPath,
                true
        );
    }

    @Override
    public CourseDetailVO restoreCourse(LoginUser actor,
                                        Long courseId,
                                        CourseVersionBO bo,
                                        HttpRequestMeta meta,
                                        String requestPath) {
        return transitionStatus(
                actor,
                courseId,
                bo,
                CourseStatus.ARCHIVED,
                CourseStatus.ONGOING,
                "RESTORE",
                AuditEventType.COURSE_RESTORED,
                meta,
                requestPath,
                false
        );
    }

    @Override
    public void deleteCourse(LoginUser actor,
                             Long courseId,
                             Integer version,
                             HttpRequestMeta meta,
                             String requestPath) {
        validateVersion(version);
        Long actorId = actor != null ? actor.getUserId() : null;
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            tx.executeWithoutResult(status -> {
                CourseAccessRequirement requirement = new CourseAccessRequirement(
                        CourseMemberRole.TEACHER,
                        true,
                        EnumSet.of(CourseStatus.PREPARING),
                        "DELETE_COURSE"
                );
                CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                        actor, courseId, requirement, "course:course:delete", meta, requestPath);
                Course current = ctx.course();
                if (!Objects.equals(current.getVersion(), version)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                for (CourseDeletableChecker checker : deletableCheckers) {
                    checker.assertDeletable(current);
                }

                LocalDateTime nowUtc = nowUtcMicros();
                String operationId = UUID.randomUUID().toString();
                String actorKey = String.valueOf(actorId);
                List<CourseLifecycleRecordVO> history = appendHistory(
                        current.getLifecycleHistory(),
                        new CourseLifecycleRecordVO(
                                "DELETE",
                                current.getStatus(),
                                null,
                                actorKey,
                                operationId,
                                UtcTimeUtils.formatUtc(nowUtc)
                        )
                );

                int updated = courseMapper.softDeleteCourse(
                        current.getId(),
                        version,
                        serializeHistory(history),
                        actorKey,
                        nowUtc
                );
                if (updated != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                for (CourseDeletedHook hook : deletedHooks) {
                    hook.onCourseDeletedInTx(current, actorId);
                }

                Map<String, Object> detail = buildAuditDetail(
                        current.getId(), current.getCourseNo(), "DELETE", current.getStatus(), null, operationId);
                auditLogService.recordInCurrentTx(
                        AuditEventType.COURSE_DELETED,
                        actorId,
                        null,
                        actor.getSessionId(),
                        actor.getClientType(),
                        meta != null ? meta.clientIp() : null,
                        true,
                        null,
                        detail
                );
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private CourseDetailVO transitionStatus(LoginUser actor,
                                            Long courseId,
                                            CourseVersionBO bo,
                                            CourseStatus fromStatus,
                                            CourseStatus toStatus,
                                            String action,
                                            AuditEventType auditEvent,
                                            HttpRequestMeta meta,
                                            String requestPath,
                                            boolean runArchiveHooks) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        validateVersion(bo.getVersion());
        Integer expectedVersion = bo.getVersion();
        Long actorId = actor != null ? actor.getUserId() : null;
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                CourseAccessRequirement requirement = new CourseAccessRequirement(
                        CourseMemberRole.TEACHER,
                        true,
                        null,
                        action + "_COURSE"
                );
                String requiredPermission = "course:course:" + action.toLowerCase(Locale.ROOT);
                CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                        actor, courseId, requirement, requiredPermission, meta, requestPath);
                Course current = ctx.course();
                // 授权通过后先判定版本，确保旧版本重试已流转状态时返回 200901 而非误报 200002。
                if (!Objects.equals(current.getVersion(), expectedVersion)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }
                if (!fromStatus.name().equals(current.getStatus())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
                }

                LocalDateTime nowUtc = nowUtcMicros();
                String operationId = UUID.randomUUID().toString();
                String actorKey = String.valueOf(actorId);
                List<CourseLifecycleRecordVO> history = appendHistory(
                        current.getLifecycleHistory(),
                        new CourseLifecycleRecordVO(
                                action,
                                fromStatus.name(),
                                toStatus.name(),
                                actorKey,
                                operationId,
                                UtcTimeUtils.formatUtc(nowUtc)
                        )
                );

                LocalDateTime openedAt = action.equals("OPEN") ? nowUtc : null;
                LocalDateTime archivedAt = action.equals("ARCHIVE") ? nowUtc : null;
                boolean clearArchivedAt = action.equals("RESTORE");
                int updated = courseMapper.updateCourseStatus(
                        current.getId(),
                        fromStatus.name(),
                        expectedVersion,
                        toStatus.name(),
                        openedAt,
                        archivedAt,
                        clearArchivedAt,
                        serializeHistory(history),
                        actorKey,
                        nowUtc
                );
                if (updated != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                if (runArchiveHooks) {
                    current.setStatus(toStatus.name());
                    current.setArchivedAt(archivedAt);
                    current.setVersion(expectedVersion + 1);
                    for (CourseArchiveHook hook : archiveHooks) {
                        hook.onCourseArchivedInTx(current, actorId, operationId, archivedAt);
                    }
                }

                Map<String, Object> detail = buildAuditDetail(
                        current.getId(), current.getCourseNo(), action, fromStatus.name(), toStatus.name(), operationId);
                auditLogService.recordInCurrentTx(
                        auditEvent,
                        actorId,
                        null,
                        actor.getSessionId(),
                        actor.getClientType(),
                        meta != null ? meta.clientIp() : null,
                        true,
                        null,
                        detail
                );

                CourseQueryRow row = courseMapper.selectCourseDetailRowById(current.getId(), false);
                return toDetailVO(row, actorId);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private CourseDetailVO tryResolveIdempotencyReplay(Long ownerUserId, String idempotencyKey, String requestHash) {
        Course existing = courseMapper.selectByOwnerAndIdempotencyKey(ownerUserId, idempotencyKey);
        if (existing == null) {
            return null;
        }
        return toIdempotentReplayVO(existing, requestHash, ownerUserId);
    }

    private CourseDetailVO toIdempotentReplayVO(Course existing, String requestHash, Long ownerUserId) {
        if (!Objects.equals(existing.getCreateRequestHash(), requestHash)) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_IDEMPOTENCY_CONFLICT);
        }
        CourseQueryRow row = courseMapper.selectCourseDetailRowById(existing.getId(), true);
        CourseDetailVO vo = toDetailVO(row, ownerUserId);
        if (Boolean.TRUE.equals(existing.getDeleted())) {
            vo.setAllowedActions(new cn.learnloop.system.course.domain.vo.CourseAllowedActionsVO(
                    false, false, false, false, false));
        }
        return vo;
    }

    private ServiceException resolveDuplicateOfferingException(Long ownerUserId,
                                                               Integer academicYear,
                                                               String term,
                                                               String name,
                                                               String className,
                                                               Long excludeCourseId) {
        String dupStatus = courseMapper.selectDuplicateOfferingStatus(
                ownerUserId, academicYear, term, name, className, excludeCourseId);
        return duplicateOfferingExceptionForStatus(dupStatus);
    }

    private ServiceException duplicateOfferingExceptionForStatus(String dupStatus) {
        if (CourseStatus.ARCHIVED.name().equals(dupStatus)) {
            return new ServiceException(CourseErrorCodeConstants.COURSE_DUPLICATE_ARCHIVED_OFFERING);
        }
        return new ServiceException(CourseErrorCodeConstants.COURSE_DUPLICATE_OFFERING);
    }

    private CoursePageFilter buildPageFilter(Long actorId, CoursePageQueryBO query) {
        CoursePageFilter filter = new CoursePageFilter();
        filter.setActorUserId(actorId);
        filter.setKeywordPattern(CourseRules.escapeLikePattern(query.getKeyword()));

        if (query.getAcademicYear() != null) {
            if (query.getAcademicYear() < CourseRules.MIN_ACADEMIC_YEAR || query.getAcademicYear() > CourseRules.MAX_ACADEMIC_YEAR) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学年超出有效范围");
            }
            filter.setAcademicYear(query.getAcademicYear());
        }
        if (CourseRules.trimToNull(query.getTerm()) != null) {
            CourseTerm term = CourseTerm.fromCode(query.getTerm());
            if (term == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学期参数不正确");
            }
            filter.setTerm(term.name());
        }
        if (CourseRules.trimToNull(query.getCourseRole()) != null) {
            CourseRoleFilter role = CourseRoleFilter.fromCode(query.getCourseRole());
            if (role == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "课程身份参数不正确");
            }
            filter.setCourseRole(role.name());
        }
        if (CourseRules.trimToNull(query.getStatus()) != null) {
            CourseStatus status = CourseStatus.fromCode(query.getStatus());
            if (status == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "课程状态参数不正确");
            }
            filter.setStatus(status.name());
        }
        return filter;
    }

    private NormalizedCreateRequest validateAndNormalizeCreate(CreateCourseBO bo) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        String name = requireNonBlankMax(bo.getName(), CourseRules.MAX_NAME_LENGTH, "课程名称");
        String className = requireNonBlankMax(bo.getClassName(), CourseRules.MAX_CLASS_NAME_LENGTH, "教学班名称");
        Integer year = bo.getAcademicYear();
        if (year == null || year < CourseRules.MIN_ACADEMIC_YEAR || year > CourseRules.MAX_ACADEMIC_YEAR) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学年必须在 2000 到 2100 之间");
        }
        CourseTerm term = CourseTerm.fromCode(bo.getTerm());
        if (term == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学期参数不正确");
        }
        String description = optionalMax(bo.getDescription(), CourseRules.MAX_DESCRIPTION_LENGTH, "课程简介");
        String objective = optionalMax(bo.getObjective(), CourseRules.MAX_OBJECTIVE_LENGTH, "教学目标");
        String coverKey = CourseRules.normalizeCoverKey(bo.getCoverKey());
        if (!CourseCoverKey.isValid(coverKey)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "课程封面参数不支持");
        }
        if (bo.getStartDate() != null && bo.getEndDate() != null && bo.getStartDate().isAfter(bo.getEndDate())) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "开课日期不能晚于结课日期");
        }
        return new NormalizedCreateRequest(name, className, year, term.name(), description, objective, coverKey, bo.getStartDate(), bo.getEndDate());
    }

    private void validateUpdateBO(UpdateCourseBO bo) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        validateVersion(bo.getVersion());
        if (!bo.hasAnyMutableField()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请至少提供一项待修改字段");
        }
        if (bo.isNamePresent()) {
            requireNonBlankMax(bo.getName(), CourseRules.MAX_NAME_LENGTH, "课程名称");
        }
        if (bo.isClassNamePresent()) {
            requireNonBlankMax(bo.getClassName(), CourseRules.MAX_CLASS_NAME_LENGTH, "教学班名称");
        }
        if (bo.isAcademicYearPresent()) {
            Integer year = bo.getAcademicYear();
            if (year == null || year < CourseRules.MIN_ACADEMIC_YEAR || year > CourseRules.MAX_ACADEMIC_YEAR) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学年必须在 2000 到 2100 之间");
            }
        }
        if (bo.isTermPresent()) {
            if (CourseTerm.fromCode(bo.getTerm()) == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学期参数不正确");
            }
        }
        if (bo.isDescriptionPresent() && bo.getDescription() != null) {
            optionalMax(bo.getDescription(), CourseRules.MAX_DESCRIPTION_LENGTH, "课程简介");
        }
        if (bo.isObjectivePresent() && bo.getObjective() != null) {
            optionalMax(bo.getObjective(), CourseRules.MAX_OBJECTIVE_LENGTH, "教学目标");
        }
        if (bo.isCoverKeyPresent() && bo.getCoverKey() != null) {
            String trimmed = CourseRules.trimToNull(bo.getCoverKey());
            if (trimmed != null && !CourseCoverKey.isValid(trimmed)) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "课程封面参数不支持");
            }
        }
    }

    private void validateVersion(Integer version) {
        if (version == null || version < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "版本号必须为大于等于 1 的整数");
        }
    }

    private String requireNonBlankMax(String raw, int maxLen, String label) {
        String trimmed = CourseRules.trimToNull(raw);
        if (trimmed == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, label + "不能为空");
        }
        if (trimmed.length() > maxLen) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, label + "长度不能超过 " + maxLen + " 个字符");
        }
        return trimmed;
    }

    private String optionalMax(String raw, int maxLen, String label) {
        String trimmed = CourseRules.trimToNull(raw);
        if (trimmed != null && trimmed.length() > maxLen) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, label + "长度不能超过 " + maxLen + " 个字符");
        }
        return trimmed;
    }

    private void populateCardFields(CourseCardVO target, CourseQueryRow row, Long actorId) {
        boolean owner = Objects.equals(row.getOwnerUserId(), actorId);
        target.setId(String.valueOf(row.getId()));
        target.setCourseNo(row.getCourseNo());
        target.setName(row.getName());
        target.setClassName(row.getClassName());
        target.setAcademicYear(row.getAcademicYear());
        target.setTerm(row.getTerm());
        target.setCoverKey(row.getCoverKey());
        target.setStartDate(row.getStartDate());
        target.setEndDate(row.getEndDate());
        target.setOwner(new CourseOwnerVO(
                String.valueOf(row.getOwnerUserId()),
                row.getOwnerRealName(),
                row.getOwnerUsername()
        ));
        target.setStatus(row.getStatus());
        target.setVersion(row.getVersion());
        target.setMyCourseRole(owner ? CourseRoleFilter.OWNER.name() : CourseRoleFilter.COLLABORATOR.name());
        target.setStudentCount(row.getStudentCount());
        target.setTeacherCount(row.getTeacherCount());
        target.setDateReminder(CourseRules.computeDateReminder(row.getStatus(), row.getStartDate(), row.getEndDate(), clock));
        target.setAllowedActions(CourseRules.computeAllowedActions(row.getStatus(), owner));
        target.setUpdateTime(UtcTimeUtils.formatUtc(row.getUpdateTime()));
    }

    private CourseDetailVO toDetailVO(CourseQueryRow row, Long actorId) {
        CourseDetailVO vo = new CourseDetailVO();
        populateCardFields(vo, row, actorId);
        vo.setDescription(row.getDescription());
        vo.setObjective(row.getObjective());
        vo.setOpenedAt(UtcTimeUtils.formatUtc(row.getOpenedAt()));
        vo.setArchivedAt(UtcTimeUtils.formatUtc(row.getArchivedAt()));
        vo.setCreateTime(UtcTimeUtils.formatUtc(row.getCreateTime()));
        vo.setLifecycleHistory(parseHistory(row.getLifecycleHistory()));
        return vo;
    }

    private List<CourseLifecycleRecordVO> appendHistory(String currentJson, CourseLifecycleRecordVO entry) {
        List<CourseLifecycleRecordVO> list = new ArrayList<>(parseHistory(currentJson));
        list.add(entry);
        return list;
    }

    private List<CourseLifecycleRecordVO> parseHistory(String json) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<CourseLifecycleRecordVO> parsed = objectMapper.readValue(json, HISTORY_LIST_TYPE);
            return parsed != null ? parsed : List.of();
        } catch (Exception ex) {
            log.error("[course][failed to parse lifecycle_history err={}]", ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.INTERNAL_SERVER_ERROR, "课程变更历史解析失败");
        }
    }

    private String serializeHistory(List<CourseLifecycleRecordVO> history) {
        return objectMapper.writeValueAsString(history);
    }

    private Map<String, Object> buildAuditDetail(Long courseId,
                                                 String courseNo,
                                                 String action,
                                                 String oldStatus,
                                                 String newStatus,
                                                 String operationId) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(courseId));
        detail.put("courseNo", courseNo);
        detail.put("action", action);
        if (oldStatus != null) {
            detail.put("oldCourseStatus", oldStatus);
        }
        if (newStatus != null) {
            detail.put("newCourseStatus", newStatus);
        }
        detail.put("operationId", operationId);
        return detail;
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.ofInstant(clock.instant().truncatedTo(ChronoUnit.MICROS), ZoneOffset.UTC);
    }

    private String extractDuplicateKeyHint(DuplicateKeyException ex) {
        Throwable cursor = ex;
        StringBuilder sb = new StringBuilder();
        while (cursor != null) {
            if (cursor.getMessage() != null) {
                sb.append(cursor.getMessage()).append(' ');
            }
            cursor = cursor.getCause();
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    private record NormalizedCreateRequest(
            String name,
            String className,
            Integer academicYear,
            String term,
            String description,
            String objective,
            String coverKey,
            LocalDate startDate,
            LocalDate endDate
    ) {
    }
}
