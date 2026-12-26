package cn.learnloop.system.course.service.task;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.CourseTask;
import cn.learnloop.system.course.domain.entity.CourseTaskEvent;
import cn.learnloop.system.course.domain.entity.CourseTaskKnowledgePoint;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.CourseTaskEventType;
import cn.learnloop.system.course.domain.enums.CourseTaskPriority;
import cn.learnloop.system.course.domain.enums.CourseTaskRequirement;
import cn.learnloop.system.course.domain.enums.CourseTaskSource;
import cn.learnloop.system.course.domain.enums.CourseTaskStatus;
import cn.learnloop.system.course.domain.enums.CourseTaskType;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.domain.task.CourseTaskActorVO;
import cn.learnloop.system.course.domain.task.CourseTaskAllowedActionsVO;
import cn.learnloop.system.course.domain.task.CourseTaskDetailVO;
import cn.learnloop.system.course.domain.task.CourseTaskEventVO;
import cn.learnloop.system.course.domain.task.CourseTaskFilter;
import cn.learnloop.system.course.domain.task.CourseTaskKnowledgeRefVO;
import cn.learnloop.system.course.domain.task.CourseTaskListItemVO;
import cn.learnloop.system.course.domain.task.CourseTaskPageQueryBO;
import cn.learnloop.system.course.domain.task.CourseTaskPublishPreviewVO;
import cn.learnloop.system.course.domain.task.CourseTaskQueryRow;
import cn.learnloop.system.course.domain.task.CreateCourseTaskBO;
import cn.learnloop.system.course.domain.task.PublishCourseTaskBO;
import cn.learnloop.system.course.domain.task.UpdateCourseTaskBO;
import cn.learnloop.system.course.mapper.CourseTaskAssignmentMapper;
import cn.learnloop.system.course.mapper.CourseTaskEventMapper;
import cn.learnloop.system.course.mapper.CourseTaskKnowledgePointMapper;
import cn.learnloop.system.course.mapper.CourseTaskMapper;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.knowledge.KnowledgePointTreeRules;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import cn.learnloop.system.system.domain.enums.AuditEventType;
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
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;

/**
 * 课程教学任务管理服务实现（Step ①：草稿协作、筛选、多知识点关联与删草稿权限）。
 * <p>写操作统一通过 {@link CourseAccessService#lockAndRequireAccessInTx} 按全局锁序加锁复核。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseTaskServiceImpl implements ICourseTaskService {

    private static final EnumSet<CourseStatus> WRITABLE_COURSE_STATUSES =
            EnumSet.of(CourseStatus.PREPARING, CourseStatus.ONGOING);

    private final CourseTaskMapper taskMapper;
    private final CourseTaskKnowledgePointMapper taskKpMapper;
    private final CourseTaskEventMapper taskEventMapper;
    private final CourseTaskAssignmentMapper taskAssignmentMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final CourseAccessService courseAccessService;
    private final AuditLogService auditLogService;
    private final ObjectMapper objectMapper;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public PageResult<CourseTaskListItemVO> pageTasks(LoginUser actor,
                                                      Long courseId,
                                                      CourseTaskPageQueryBO query,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        CourseAccessContext ctx = courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, "LIST_TASKS"),
                meta,
                requestPath
        );
        if (query == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "查询参数不能为空");
        }
        CourseTaskFilter filter = buildFilter(actor, courseId, query, meta, requestPath);
        try {
            long total = taskMapper.countTaskPage(filter);
            if (total == 0L) {
                return PageResult.empty(0L);
            }
            long offset = (long) (query.getPageNo() - 1) * query.getPageSize();
            List<CourseTaskQueryRow> rows = taskMapper.selectTaskPage(filter, offset, query.getPageSize());
            if (rows == null || rows.isEmpty()) {
                return PageResult.empty(total);
            }

            List<Long> taskIds = rows.stream().map(CourseTaskQueryRow::getId).toList();
            List<CourseTaskKnowledgePoint> links = taskKpMapper.selectByTaskIds(courseId, taskIds);
            Map<Long, List<CourseTaskKnowledgeRefVO>> kpMap = loadKnowledgeRefMap(courseId, links);

            List<CourseTaskListItemVO> list = new ArrayList<>(rows.size());
            for (CourseTaskQueryRow row : rows) {
                CourseTaskListItemVO item = new CourseTaskListItemVO();
                populateListItem(item, row, ctx, kpMap.getOrDefault(row.getId(), List.of()));
                list.add(item);
            }
            return new PageResult<>(list, total);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[task][db error listing tasks courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public CourseTaskDetailVO getTaskDetail(LoginUser actor,
                                            Long courseId,
                                            Long taskId,
                                            HttpRequestMeta meta,
                                            String requestPath) {
        CourseAccessContext ctx = courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, "QUERY_TASK"),
                meta,
                requestPath
        );
        try {
            requireActiveTaskInCourse(actor, courseId, taskId, "QUERY_TASK", meta, requestPath);
            return loadDetailVO(ctx, taskId);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[task][db error querying task courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public CourseTaskDetailVO createDraft(LoginUser actor,
                                          Long courseId,
                                          CreateCourseTaskBO bo,
                                          String idempotencyKey,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        if (idempotencyKey != null && !CourseRules.isValidIdempotencyKey(idempotencyKey)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "Idempotency-Key 格式不正确");
        }

        NormalizedDraft req = normalizeCreate(bo);
        String requestHash = CourseTaskRules.computeCreateRequestHash(
                req.title, req.taskType, req.instructions, req.learningObjective,
                req.estimatedMinutes, req.priority, req.requirement, req.dueAtUtc, req.pointIds);

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> createDraftInTx(actor, courseId, req, idempotencyKey, requestHash, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            if (idempotencyKey != null) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_IDEMPOTENCY_CONFLICT);
            }
            throw ex;
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[task][db error creating draft courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private CourseTaskDetailVO createDraftInTx(LoginUser actor,
                                               Long courseId,
                                               NormalizedDraft req,
                                               String idempotencyKey,
                                               String requestHash,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITABLE_COURSE_STATUSES, "CREATE_TASK"),
                "course:task:create",
                meta,
                requestPath
        );
        Long actorId = actor.getUserId();

        if (idempotencyKey != null) {
            CourseTask existing = taskMapper.selectByCourseCreatorAndIdempotencyKey(courseId, actorId, idempotencyKey);
            if (existing != null) {
                if (!Objects.equals(existing.getCreateRequestHash(), requestHash)
                        || Boolean.TRUE.equals(existing.getDeleted())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_IDEMPOTENCY_CONFLICT);
                }
                return loadDetailVO(ctx, existing.getId());
            }
        }

        if (!req.pointIds.isEmpty()) {
            validateAndVerifyPointsInTx(actor, courseId, req.pointIds, Set.of(), "CREATE_TASK", meta, requestPath);
        }

        LocalDateTime nowUtc = nowUtcMicros();
        String actorKey = String.valueOf(actorId);
        CourseTask entity = new CourseTask();
        entity.setCourseId(courseId);
        entity.setTitle(req.title);
        entity.setTaskType(req.taskType);
        entity.setInstructions(req.instructions);
        entity.setLearningObjective(req.learningObjective);
        entity.setEstimatedMinutes(req.estimatedMinutes);
        entity.setPriority(req.priority);
        entity.setRequirement(req.requirement);
        entity.setDueAt(req.dueAtUtc);
        entity.setStatus(CourseTaskStatus.DRAFT.name());
        entity.setSource(CourseTaskSource.MANUAL.name());
        entity.setCreatedBy(actorId);
        entity.setUpdatedBy(actorId);
        entity.setPublishedBy(null);
        entity.setPublishedAt(null);
        entity.setWithdrawnAt(null);
        entity.setVersion(1);
        entity.setCreateIdempotencyKey(idempotencyKey);
        entity.setCreateRequestHash(idempotencyKey != null ? requestHash : null);
        entity.setCreator(actorKey);
        entity.setCreateTime(nowUtc);
        entity.setUpdater(actorKey);
        entity.setUpdateTime(nowUtc);
        entity.setDeleted(false);
        taskMapper.insertTask(entity);

        if (!req.pointIds.isEmpty()) {
            taskKpMapper.batchInsert(courseId, entity.getId(), req.pointIds);
        }
        return loadDetailVO(ctx, entity.getId());
    }

    @Override
    public CourseTaskDetailVO updateDraft(LoginUser actor,
                                          Long courseId,
                                          Long taskId,
                                          UpdateCourseTaskBO bo,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        validateUpdateBO(bo);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> updateDraftInTx(actor, courseId, taskId, bo, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[task][db error updating draft courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private CourseTaskDetailVO updateDraftInTx(LoginUser actor,
                                               Long courseId,
                                               Long taskId,
                                               UpdateCourseTaskBO bo,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITABLE_COURSE_STATUSES, "UPDATE_TASK"),
                "course:task:update",
                meta,
                requestPath
        );
        CourseTask current = loadOwnedTaskForUpdateInTx(actor, courseId, taskId, "UPDATE_TASK", meta, requestPath);
        if (!Objects.equals(current.getVersion(), bo.getVersion())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }
        if (CourseTaskStatus.WITHDRAWN.name().equals(current.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_WITHDRAWN);
        }
        if (!CourseTaskStatus.DRAFT.name().equals(current.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_UPDATE_NOT_ALLOWED,
                    "已发布任务的受限修改将在后续版本开放，当前仅支持编辑草稿");
        }

        String title = bo.isTitlePresent() ? optionalMax(bo.getTitle(), CourseTaskRules.MAX_TITLE_LENGTH, "任务标题") : current.getTitle();
        String taskType = bo.isTaskTypePresent() ? normalizeOptionalTaskType(bo.getTaskType()) : current.getTaskType();
        String instructions = bo.isInstructionsPresent()
                ? optionalMax(bo.getInstructions(), CourseTaskRules.MAX_INSTRUCTIONS_LENGTH, "任务说明")
                : current.getInstructions();
        String learningObjective = bo.isLearningObjectivePresent()
                ? optionalMax(bo.getLearningObjective(), CourseTaskRules.MAX_OBJECTIVE_LENGTH, "学习目标")
                : current.getLearningObjective();
        Integer estimatedMinutes = bo.isEstimatedMinutesPresent()
                ? validateOptionalMinutes(bo.getEstimatedMinutes())
                : current.getEstimatedMinutes();
        String priority;
        if (bo.isPriorityPresent()) {
            if (bo.getPriority() == null || CourseTaskRules.trimToNull(bo.getPriority()) == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "优先级不能为空");
            }
            priority = normalizePriorityOrBadRequest(bo.getPriority());
        } else {
            priority = current.getPriority();
        }
        String requirement;
        if (bo.isRequirementPresent()) {
            if (bo.getRequirement() == null || CourseTaskRules.trimToNull(bo.getRequirement()) == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "完成要求不能为空");
            }
            requirement = normalizeRequirementOrBadRequest(bo.getRequirement());
        } else {
            requirement = current.getRequirement();
        }
        LocalDateTime dueAt = bo.isDueAtPresent() ? parseDueAtOrBadRequest(bo.getDueAt()) : current.getDueAt();

        List<CourseTaskKnowledgePoint> existingLinks = taskKpMapper.selectByTask(courseId, taskId);
        Set<Long> existingPointIds = new LinkedHashSet<>();
        for (CourseTaskKnowledgePoint link : existingLinks) {
            existingPointIds.add(link.getPointId());
        }

        boolean pointsChanged = false;
        Set<Long> targetPointIds = existingPointIds;
        if (bo.isPointIdsPresent()) {
            targetPointIds = parsePointIds(bo.getPointIds());
            // Allow keeping already-linked ARCHIVED points while forbidding newly added ARCHIVED points
            if (!targetPointIds.isEmpty()) {
                validateAndVerifyPointsInTx(actor, courseId, targetPointIds, existingPointIds, "UPDATE_TASK", meta, requestPath);
            }
            pointsChanged = !targetPointIds.equals(existingPointIds);
        }

        boolean fieldsChanged = !Objects.equals(title, current.getTitle())
                || !Objects.equals(taskType, current.getTaskType())
                || !Objects.equals(instructions, current.getInstructions())
                || !Objects.equals(learningObjective, current.getLearningObjective())
                || !Objects.equals(estimatedMinutes, current.getEstimatedMinutes())
                || !Objects.equals(priority, current.getPriority())
                || !Objects.equals(requirement, current.getRequirement())
                || !Objects.equals(dueAt, current.getDueAt());

        if (!fieldsChanged && !pointsChanged) {
            return loadDetailVO(ctx, taskId);
        }

        Long actorId = actor.getUserId();
        LocalDateTime nowUtc = nowUtcMicros();
        int updated = taskMapper.updateDraftTask(
                courseId, taskId, bo.getVersion(),
                title, taskType, instructions, learningObjective,
                estimatedMinutes, priority, requirement, dueAt,
                actorId, String.valueOf(actorId), nowUtc
        );
        if (updated != 1) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }

        if (pointsChanged) {
            taskKpMapper.deleteByTask(courseId, taskId);
            if (!targetPointIds.isEmpty()) {
                taskKpMapper.batchInsert(courseId, taskId, targetPointIds);
            }
        }
        return loadDetailVO(ctx, taskId);
    }

    @Override
    public void deleteDraft(LoginUser actor,
                            Long courseId,
                            Long taskId,
                            Integer version,
                            HttpRequestMeta meta,
                            String requestPath) {
        validateVersion(version);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            tx.executeWithoutResult(status -> {
                CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                        actor,
                        courseId,
                        new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITABLE_COURSE_STATUSES, "DELETE_TASK"),
                        "course:task:delete",
                        meta,
                        requestPath
                );
                CourseTask current = loadOwnedTaskForUpdateInTx(actor, courseId, taskId, "DELETE_TASK", meta, requestPath);
                // Only active teacher who is creator OR current course owner may delete draft
                boolean isCreator = Objects.equals(current.getCreatedBy(), actor.getUserId());
                if (!ctx.owner() && !isCreator) {
                    throw new CourseAccessDeniedInTxException(
                            actor.getUserId(),
                            actor.getSessionId(),
                            actor.getClientType(),
                            meta != null ? meta.clientIp() : null,
                            courseId,
                            ctx.course().getCourseNo(),
                            "DELETE_TASK",
                            CourseAccessService.REASON_OWNER_REQUIRED,
                            requestPath,
                            "COURSE_TASK"
                    );
                }
                if (!Objects.equals(current.getVersion(), version)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }
                if (CourseTaskStatus.WITHDRAWN.name().equals(current.getStatus())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_WITHDRAWN);
                }
                if (!CourseTaskStatus.DRAFT.name().equals(current.getStatus())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_UPDATE_NOT_ALLOWED,
                            "仅草稿状态任务允许删除");
                }
                Long actorId = actor.getUserId();
                int deleted = taskMapper.softDeleteDraft(
                        courseId, taskId, version, actorId, String.valueOf(actorId), nowUtcMicros());
                if (deleted != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[task][db error deleting draft courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public CourseTaskPublishPreviewVO getPublishPreview(LoginUser actor,
                                                        Long courseId,
                                                        Long taskId,
                                                        HttpRequestMeta meta,
                                                        String requestPath) {
        CourseAccessContext ctx = courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, "PREVIEW_PUBLISH_TASK"),
                meta,
                requestPath
        );
        try {
            CourseTask task = requireActiveTaskInCourse(actor, courseId, taskId, "PREVIEW_PUBLISH_TASK", meta, requestPath);

            List<CourseTaskKnowledgePoint> links = taskKpMapper.selectByTask(courseId, taskId);
            List<KnowledgePoint> linkedPoints = loadKnowledgePointsForTask(courseId, links);
            List<CourseTaskKnowledgeRefVO> kpRefs = loadKnowledgeRefMap(courseId, links)
                    .getOrDefault(taskId, List.of());
            List<CourseTaskKnowledgeRefVO> archivedRefs = kpRefs.stream()
                    .filter(r -> !KnowledgePointStatus.ACTIVE.name().equals(r.getStatus()))
                    .toList();

            LocalDateTime nowUtc = nowUtcMicros();
            List<String> blockerCodes = CourseTaskRules.collectPublishBlockers(
                    ctx.course().getStatus(), task, linkedPoints, nowUtc);
            List<CourseTaskPublishPreviewVO.Blocker> blockers = buildBlockers(blockerCodes, archivedRefs);
            if (!CourseTaskStatus.DRAFT.name().equals(task.getStatus())) {
                blockers.add(0, new CourseTaskPublishPreviewVO.Blocker(
                        "TASK_NOT_DRAFT", "仅草稿状态任务可以确认发布"));
            }

            long eligibleCount = taskAssignmentMapper.countEligibleActiveStudents(courseId);
            Course course = ctx.course();
            CourseTaskPublishPreviewVO preview = new CourseTaskPublishPreviewVO();
            preview.setTaskId(String.valueOf(task.getId()));
            preview.setCourseId(String.valueOf(course.getId()));
            preview.setCourseName(course.getName());
            preview.setClassName(course.getClassName());
            preview.setAcademicYear(course.getAcademicYear());
            preview.setTerm(course.getTerm());
            preview.setCourseStatus(course.getStatus());
            preview.setTaskStatus(task.getStatus());
            preview.setVersion(task.getVersion() == null ? 1 : task.getVersion());
            preview.setTitle(task.getTitle());
            preview.setTaskType(task.getTaskType());
            preview.setInstructions(task.getInstructions());
            preview.setLearningObjective(task.getLearningObjective());
            preview.setEstimatedMinutes(task.getEstimatedMinutes());
            preview.setPriority(task.getPriority());
            preview.setRequirement(task.getRequirement());
            preview.setDueAt(UtcTimeUtils.formatUtc(task.getDueAt()));
            preview.setEligibleStudentCount(eligibleCount);
            preview.setKnowledgePoints(kpRefs);
            preview.setArchivedKnowledgePoints(archivedRefs);
            preview.setCanPublish(blockers.isEmpty());
            preview.setBlockingReasons(blockers);
            return preview;
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[task][db error previewing publish courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public CourseTaskDetailVO publishTask(LoginUser actor,
                                          Long courseId,
                                          Long taskId,
                                          PublishCourseTaskBO bo,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        validateVersion(bo.getVersion());

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> publishTaskInTx(actor, courseId, taskId, bo.getVersion(), meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[task][db error publishing task courseId={} taskId={} err={}]",
                    courseId, taskId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private CourseTaskDetailVO publishTaskInTx(LoginUser actor,
                                               Long courseId,
                                               Long taskId,
                                               int expectedVersion,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        // 全局无死锁锁序：sys_user(T) -> course(C) -> course_member(T) -> sys_session(T) -> course_task(K)。
        // 绝不在持有 course(C) 锁后对学生 sys_user 加 FOR UPDATE 锁，避免与账号启用事务死锁。
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, "PUBLISH_TASK"),
                "course:task:publish",
                meta,
                requestPath
        );
        CourseTask current = loadOwnedTaskForUpdateInTx(actor, courseId, taskId, "PUBLISH_TASK", meta, requestPath);
        if (!Objects.equals(current.getVersion(), expectedVersion)) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }
        if (CourseTaskStatus.WITHDRAWN.name().equals(current.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_WITHDRAWN);
        }
        if (!CourseTaskStatus.DRAFT.name().equals(current.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_UPDATE_NOT_ALLOWED, "该任务已发布，无需重复发布");
        }
        if (!CourseStatus.ONGOING.name().equals(ctx.course().getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED, "仅进行中课程可以发布教学任务");
        }

        // 持锁重读全部关联知识点（flushCache=true），逐一核验归属本课、类型为 POINT、未删除且全部为 ACTIVE
        List<CourseTaskKnowledgePoint> links = taskKpMapper.selectByTask(courseId, taskId);
        List<KnowledgePoint> linkedPoints = loadKnowledgePointsForTask(courseId, links);
        for (int i = 0; i < linkedPoints.size(); i++) {
            KnowledgePoint kp = linkedPoints.get(i);
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    kp != null ? kp.getCourseId() : null,
                    actor,
                    "KNOWLEDGE_POINT",
                    "PUBLISH_TASK",
                    meta,
                    requestPath
            );
        }

        LocalDateTime publishedAt = nowUtcMicros();
        List<String> blockerCodes = CourseTaskRules.collectPublishBlockers(
                ctx.course().getStatus(), current, linkedPoints, publishedAt);
        if (!blockerCodes.isEmpty()) {
            List<CourseTaskKnowledgeRefVO> archivedRefs = loadKnowledgeRefMap(courseId, links)
                    .getOrDefault(taskId, List.of()).stream()
                    .filter(r -> !KnowledgePointStatus.ACTIVE.name().equals(r.getStatus()))
                    .toList();
            List<CourseTaskPublishPreviewVO.Blocker> blockers = buildBlockers(blockerCodes, archivedRefs);
            String msg = blockers.stream().map(CourseTaskPublishPreviewVO.Blocker::getMessage)
                    .collect(java.util.stream.Collectors.joining("；"));
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_PUBLISH_NOT_READY, msg);
        }

        Long actorId = actor.getUserId();
        int updated = taskMapper.markPublished(
                courseId, taskId, expectedVersion, actorId, publishedAt, String.valueOf(actorId));
        if (updated != 1) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
        }
        int newVersion = expectedVersion + 1;

        boolean requiredForStudent = CourseTaskRequirement.REQUIRED.name().equals(current.getRequirement());
        int assignedCount = taskAssignmentMapper.insertOnPublish(
                courseId, taskId, publishedAt, requiredForStudent, current.getDueAt());

        Map<String, Object> afterData = new LinkedHashMap<>();
        afterData.put("status", CourseTaskStatus.PUBLISHED.name());
        afterData.put("requirement", current.getRequirement());
        afterData.put("priority", current.getPriority());
        afterData.put("dueAt", UtcTimeUtils.formatUtc(current.getDueAt()));
        afterData.put("knowledgePointCount", linkedPoints.size());
        afterData.put("assignedCount", assignedCount);

        CourseTaskEvent event = new CourseTaskEvent();
        event.setCourseId(courseId);
        event.setTaskId(taskId);
        event.setActorUserId(actorId);
        event.setEventType(CourseTaskEventType.PUBLISHED.name());
        event.setTaskVersion(newVersion);
        event.setBeforeData(null);
        event.setAfterData(objectMapper.writeValueAsString(afterData));
        event.setReason(null);
        event.setOccurredAt(publishedAt);
        taskEventMapper.insertEvent(event);

        // 普通敏感变更：直写安全审计，失败整事务回滚，不留部分发布或半截分配。
        // 严格白名单脱敏：仅记录标识与计数，不写任务标题、正文、知识点名或学生个人列表。
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(courseId));
        detail.put("courseNo", ctx.course().getCourseNo());
        detail.put("taskId", String.valueOf(taskId));
        detail.put("taskVersion", newVersion);
        detail.put("requirement", current.getRequirement());
        detail.put("assignedCount", assignedCount);
        detail.put("knowledgePointCount", linkedPoints.size());
        detail.put("action", "PUBLISH_TASK");
        detail.put("operationId", UUID.randomUUID().toString());
        auditLogService.recordInCurrentTx(
                AuditEventType.COURSE_TASK_PUBLISHED,
                actorId,
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );

        return loadDetailVO(ctx, taskId);
    }

    private List<KnowledgePoint> loadKnowledgePointsForTask(Long courseId,
                                                            List<CourseTaskKnowledgePoint> links) {
        if (links == null || links.isEmpty()) {
            return List.of();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (CourseTaskKnowledgePoint link : links) {
            ids.add(link.getPointId());
        }
        List<KnowledgePoint> found = knowledgePointMapper.selectAnyByIds(ids);
        Map<Long, KnowledgePoint> byId = new HashMap<>();
        if (found != null) {
            for (KnowledgePoint kp : found) {
                if (Objects.equals(courseId, kp.getCourseId())) {
                    byId.put(kp.getId(), kp);
                }
            }
        }
        List<KnowledgePoint> result = new ArrayList<>(ids.size());
        for (Long id : ids) {
            result.add(byId.get(id));
        }
        return result;
    }

    private List<CourseTaskPublishPreviewVO.Blocker> buildBlockers(List<String> codes,
                                                                   List<CourseTaskKnowledgeRefVO> archivedRefs) {
        List<CourseTaskPublishPreviewVO.Blocker> blockers = new ArrayList<>(codes.size());
        for (String code : codes) {
            String message = switch (code) {
                case CourseTaskRules.BLOCKER_COURSE_NOT_ONGOING -> "仅进行中课程可以确认发布任务，请先开启课程";
                case CourseTaskRules.BLOCKER_MISSING_TITLE -> "请填写任务标题";
                case CourseTaskRules.BLOCKER_MISSING_TASK_TYPE -> "请选择活动类型";
                case CourseTaskRules.BLOCKER_MISSING_INSTRUCTIONS -> "请填写任务说明";
                case CourseTaskRules.BLOCKER_DUE_AT_PAST -> "截止时间须晚于当前时间，请调整或清除截止时间";
                case CourseTaskRules.BLOCKER_NO_KNOWLEDGE_POINT -> "请至少关联 1 个本课程有效知识点";
                case CourseTaskRules.BLOCKER_INVALID_KNOWLEDGE_POINTS -> "存在无效或已删除的关联知识点，请先移除或替换";
                case CourseTaskRules.BLOCKER_ARCHIVED_KNOWLEDGE_POINTS -> {
                    String names = archivedRefs.stream()
                            .map(CourseTaskKnowledgeRefVO::getFullPath)
                            .collect(java.util.stream.Collectors.joining("、"));
                    yield names.isEmpty()
                            ? "存在已停用知识点，请先移除或替换为正常使用的知识点"
                            : "以下关联知识点已停用，须先移除或替换后再发布：" + names;
                }
                default -> "任务不满足发布条件";
            };
            blockers.add(new CourseTaskPublishPreviewVO.Blocker(code, message));
        }
        return blockers;
    }

    private CourseTask requireActiveTaskInCourse(LoginUser actor,
                                                 Long courseId,
                                                 Long taskId,
                                                 String action,
                                                 HttpRequestMeta meta,
                                                 String requestPath) {
        CourseTask any = taskMapper.selectAnyById(taskId);
        courseAccessService.verifyResourceBelongsToCourse(
                courseId,
                any != null ? any.getCourseId() : null,
                actor,
                "COURSE_TASK",
                action,
                meta,
                requestPath
        );
        if (Boolean.TRUE.equals(any.getDeleted())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_UPDATE_NOT_ALLOWED, "任务不存在或已删除");
        }
        return any;
    }

    private CourseTask loadOwnedTaskForUpdateInTx(LoginUser actor,
                                                  Long courseId,
                                                  Long taskId,
                                                  String action,
                                                  HttpRequestMeta meta,
                                                  String requestPath) {
        requireActiveTaskInCourse(actor, courseId, taskId, action, meta, requestPath);
        CourseTask locked = taskMapper.selectActiveByIdForUpdate(courseId, taskId);
        if (locked == null) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_UPDATE_NOT_ALLOWED, "任务不存在或已删除");
        }
        return locked;
    }

    private void validateAndVerifyPointsInTx(LoginUser actor,
                                             Long courseId,
                                             Set<Long> targetPointIds,
                                             Set<Long> allowedExistingArchivedIds,
                                             String action,
                                             HttpRequestMeta meta,
                                             String requestPath) {
        List<KnowledgePoint> found = knowledgePointMapper.selectAnyByIds(targetPointIds);
        Map<Long, KnowledgePoint> byId = new HashMap<>();
        if (found != null) {
            for (KnowledgePoint kp : found) {
                byId.put(kp.getId(), kp);
            }
        }
        for (Long pointId : targetPointIds) {
            KnowledgePoint kp = byId.get(pointId);
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    kp != null ? kp.getCourseId() : null,
                    actor,
                    "KNOWLEDGE_POINT",
                    action,
                    meta,
                    requestPath
            );
            if (Boolean.TRUE.equals(kp.getDeleted())) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "所选知识点不存在或已删除");
            }
            if (!KnowledgeNodeType.POINT.name().equals(kp.getNodeType())) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "教学任务不能关联章节，只能关联具体知识点");
            }
            if (!KnowledgePointStatus.ACTIVE.name().equals(kp.getStatus())
                    && !allowedExistingArchivedIds.contains(kp.getId())) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                        "不能新增关联已停用的知识点：" + kp.getName());
            }
        }
    }

    private CourseTaskFilter buildFilter(LoginUser actor,
                                         Long courseId,
                                         CourseTaskPageQueryBO query,
                                         HttpRequestMeta meta,
                                         String requestPath) {
        CourseTaskFilter filter = new CourseTaskFilter();
        filter.setCourseId(courseId);

        String rawStatus = CourseTaskRules.trimToNull(query.getStatus());
        if (rawStatus != null) {
            CourseTaskStatus status = CourseTaskStatus.fromCode(rawStatus);
            if (status == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "任务状态筛选参数不正确");
            }
            filter.setStatus(status.name());
        }
        String rawType = CourseTaskRules.trimToNull(query.getTaskType());
        if (rawType != null) {
            CourseTaskType type = CourseTaskType.fromCode(rawType);
            if (type == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "任务类型筛选参数不正确");
            }
            filter.setTaskType(type.name());
        }
        String rawReq = CourseTaskRules.trimToNull(query.getRequirement());
        if (rawReq != null) {
            CourseTaskRequirement req = CourseTaskRequirement.fromCode(rawReq);
            if (req == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "完成要求筛选参数不正确");
            }
            filter.setRequirement(req.name());
        }
        filter.setKeywordPattern(CourseRules.escapeLikePattern(query.getKeyword()));
        String rawPointId = CourseTaskRules.trimToNull(query.getPointId());
        if (rawPointId != null) {
            Long pointId = parsePositiveId(rawPointId, "pointId");
            KnowledgePoint kp = knowledgePointMapper.selectAnyById(pointId);
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    kp != null ? kp.getCourseId() : null,
                    actor,
                    "KNOWLEDGE_POINT",
                    "LIST_TASKS",
                    meta,
                    requestPath
            );
            filter.setPointId(pointId);
        }
        LocalDateTime dueFrom = parseDueAtOrBadRequest(query.getDueFrom());
        LocalDateTime dueTo = parseDueAtOrBadRequest(query.getDueTo());
        if (dueFrom != null && dueTo != null && dueFrom.isAfter(dueTo)) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "截止时间起点不能晚于终点");
        }
        filter.setDueFromUtc(dueFrom);
        filter.setDueToUtc(dueTo);
        return filter;
    }

    private CourseTaskDetailVO loadDetailVO(CourseAccessContext ctx, Long taskId) {
        Long courseId = ctx.course().getId();
        CourseTaskQueryRow row = taskMapper.selectTaskDetailRow(courseId, taskId);
        if (row == null) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_TASK_UPDATE_NOT_ALLOWED, "任务不存在或已删除");
        }
        List<CourseTaskKnowledgePoint> links = taskKpMapper.selectByTask(courseId, taskId);
        Map<Long, List<CourseTaskKnowledgeRefVO>> kpMap = loadKnowledgeRefMap(courseId, links);
        List<CourseTaskEventVO> events = loadEvents(courseId, taskId);

        CourseTaskDetailVO vo = new CourseTaskDetailVO();
        populateListItem(vo, row, ctx, kpMap.getOrDefault(taskId, List.of()));
        vo.setInstructions(row.getInstructions());
        vo.setLearningObjective(row.getLearningObjective());
        vo.setEstimatedMinutes(row.getEstimatedMinutes());
        vo.setWithdrawnAt(UtcTimeUtils.formatUtc(row.getWithdrawnAt()));
        vo.setEvents(events);
        return vo;
    }

    private Map<Long, List<CourseTaskKnowledgeRefVO>> loadKnowledgeRefMap(Long courseId,
                                                                            Collection<CourseTaskKnowledgePoint> links) {
        Map<Long, List<CourseTaskKnowledgeRefVO>> result = new LinkedHashMap<>();
        if (links == null || links.isEmpty()) {
            return result;
        }
        List<KnowledgePoint> allNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
        Map<Long, KnowledgePoint> byId = new HashMap<>();
        if (allNodes != null) {
            for (KnowledgePoint kp : allNodes) {
                byId.put(kp.getId(), kp);
            }
        }
        for (CourseTaskKnowledgePoint link : links) {
            KnowledgePoint kp = byId.get(link.getPointId());
            if (kp == null) {
                continue;
            }
            CourseTaskKnowledgeRefVO ref = new CourseTaskKnowledgeRefVO(
                    String.valueOf(kp.getId()),
                    kp.getName(),
                    KnowledgePointTreeRules.buildFullPath(kp.getId(), byId),
                    kp.getStatus()
            );
            result.computeIfAbsent(link.getTaskId(), ignored -> new ArrayList<>()).add(ref);
        }
        for (List<CourseTaskKnowledgeRefVO> refs : result.values()) {
            refs.sort(Comparator.comparing(CourseTaskKnowledgeRefVO::getFullPath)
                    .thenComparing(CourseTaskKnowledgeRefVO::getId));
        }
        return result;
    }

    private List<CourseTaskEventVO> loadEvents(Long courseId, Long taskId) {
        List<CourseTaskEventMapper.EventRow> rows = taskEventMapper.selectByTask(courseId, taskId);
        if (rows == null || rows.isEmpty()) {
            return List.of();
        }
        List<CourseTaskEventVO> list = new ArrayList<>(rows.size());
        for (CourseTaskEventMapper.EventRow row : rows) {
            CourseTaskEventVO vo = new CourseTaskEventVO();
            vo.setId(String.valueOf(row.id()));
            vo.setEventType(row.eventType());
            vo.setTaskVersion(row.taskVersion());
            vo.setActor(toActorVO(row.actorUserId(), row.actorUsername(), row.actorRealName()));
            vo.setReason(row.reason());
            vo.setOccurredAt(UtcTimeUtils.formatUtc(row.occurredAt()));
            list.add(vo);
        }
        return list;
    }

    private void populateListItem(CourseTaskListItemVO target,
                                  CourseTaskQueryRow row,
                                  CourseAccessContext ctx,
                                  List<CourseTaskKnowledgeRefVO> knowledgePoints) {
        Course course = ctx.course();
        boolean courseWritable = !CourseStatus.ARCHIVED.name().equals(course.getStatus());
        boolean isDraft = CourseTaskStatus.DRAFT.name().equals(row.getStatus());
        boolean isCreator = Objects.equals(row.getCreatedBy(), ctx.actorUser().getId());
        boolean hasArchived = knowledgePoints.stream()
                .anyMatch(kp -> !KnowledgePointStatus.ACTIVE.name().equals(kp.getStatus()));

        target.setId(String.valueOf(row.getId()));
        target.setCourseId(String.valueOf(row.getCourseId()));
        target.setTitle(row.getTitle());
        target.setTaskType(row.getTaskType());
        target.setPriority(row.getPriority());
        target.setRequirement(row.getRequirement());
        target.setDueAt(UtcTimeUtils.formatUtc(row.getDueAt()));
        target.setStatus(row.getStatus());
        target.setSource(row.getSource());
        target.setVersion(row.getVersion() == null ? 1 : row.getVersion());
        target.setKnowledgePointCount(knowledgePoints.size());
        target.setAssignedCount(row.getAssignedCount());
        target.setHasArchivedKnowledgePoint(hasArchived);
        target.setCreatedBy(toActorVO(row.getCreatedBy(), row.getCreatedByUsername(), row.getCreatedByRealName()));
        target.setUpdatedBy(toActorVO(row.getUpdatedBy(), row.getUpdatedByUsername(), row.getUpdatedByRealName()));
        target.setPublishedBy(toActorVO(row.getPublishedBy(), row.getPublishedByUsername(), row.getPublishedByRealName()));
        target.setPublishedAt(UtcTimeUtils.formatUtc(row.getPublishedAt()));
        target.setCreateTime(UtcTimeUtils.formatUtc(row.getCreateTime()));
        target.setUpdateTime(UtcTimeUtils.formatUtc(row.getUpdateTime()));
        target.setKnowledgePoints(knowledgePoints);
        target.setAllowedActions(new CourseTaskAllowedActionsVO(
                courseWritable && isDraft,
                courseWritable && isDraft,
                courseWritable && isDraft && (ctx.owner() || isCreator)
        ));
    }

    private static CourseTaskActorVO toActorVO(Long userId, String username, String realName) {
        if (userId == null) {
            return null;
        }
        return new CourseTaskActorVO(String.valueOf(userId), username, realName);
    }

    private NormalizedDraft normalizeCreate(CreateCourseTaskBO bo) {
        String title = optionalMax(bo.getTitle(), CourseTaskRules.MAX_TITLE_LENGTH, "任务标题");
        String taskType = normalizeOptionalTaskType(bo.getTaskType());
        String instructions = optionalMax(bo.getInstructions(), CourseTaskRules.MAX_INSTRUCTIONS_LENGTH, "任务说明");
        String learningObjective = optionalMax(bo.getLearningObjective(), CourseTaskRules.MAX_OBJECTIVE_LENGTH, "学习目标");
        Integer estimatedMinutes = validateOptionalMinutes(bo.getEstimatedMinutes());
        String priority = normalizePriorityOrBadRequest(bo.getPriority());
        String requirement = normalizeRequirementOrBadRequest(bo.getRequirement());
        LocalDateTime dueAtUtc = parseDueAtOrBadRequest(bo.getDueAt());
        Set<Long> pointIds = parsePointIds(bo.getPointIds());
        return new NormalizedDraft(title, taskType, instructions, learningObjective,
                estimatedMinutes, priority, requirement, dueAtUtc, pointIds);
    }

    private void validateUpdateBO(UpdateCourseTaskBO bo) {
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
    }

    private static String optionalMax(String raw, int maxLen, String label) {
        String trimmed = CourseTaskRules.trimToNull(raw);
        if (trimmed != null && trimmed.length() > maxLen) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, label + "不能超过 " + maxLen + " 个字符");
        }
        return trimmed;
    }

    private static String normalizeOptionalTaskType(String raw) {
        String trimmed = CourseTaskRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        CourseTaskType parsed = CourseTaskType.fromCode(trimmed);
        if (parsed == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "任务类型参数不正确");
        }
        return parsed.name();
    }

    private static String normalizePriorityOrBadRequest(String raw) {
        try {
            return CourseTaskRules.normalizePriority(raw);
        } catch (IllegalArgumentException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, ex.getMessage());
        }
    }

    private static String normalizeRequirementOrBadRequest(String raw) {
        try {
            return CourseTaskRules.normalizeRequirement(raw);
        } catch (IllegalArgumentException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, ex.getMessage());
        }
    }

    private static Integer validateOptionalMinutes(Integer minutes) {
        if (minutes == null) {
            return null;
        }
        if (minutes < 1 || minutes > CourseTaskRules.MAX_ESTIMATED_MINUTES) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "预计时长须在 1 到 10080 分钟之间");
        }
        return minutes;
    }

    private static LocalDateTime parseDueAtOrBadRequest(String raw) {
        try {
            return CourseTaskRules.parseOptionalDueAtUtc(raw);
        } catch (IllegalArgumentException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, ex.getMessage());
        }
    }

    private static Set<Long> parsePointIds(List<String> rawIds) {
        if (rawIds == null || rawIds.isEmpty()) {
            return Set.of();
        }
        Set<Long> ids = new LinkedHashSet<>();
        for (String raw : rawIds) {
            ids.add(parsePositiveId(raw, "pointIds"));
        }
        if (ids.size() > CourseTaskRules.MAX_KNOWLEDGE_POINTS) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST,
                    "单个任务最多关联 " + CourseTaskRules.MAX_KNOWLEDGE_POINTS + " 个知识点");
        }
        return ids;
    }

    private static Long parsePositiveId(String raw, String field) {
        String trimmed = CourseTaskRules.trimToNull(raw);
        if (trimmed == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, field + " 包含非法 ID");
        }
        try {
            long val = Long.parseLong(trimmed);
            if (val <= 0) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, field + " 包含非法 ID");
            }
            return val;
        } catch (NumberFormatException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, field + " 包含非法 ID");
        }
    }

    private static void validateVersion(Integer version) {
        if (version == null || version < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "版本号必须为正整数");
        }
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    private record NormalizedDraft(
            String title,
            String taskType,
            String instructions,
            String learningObjective,
            Integer estimatedMinutes,
            String priority,
            String requirement,
            LocalDateTime dueAtUtc,
            Set<Long> pointIds
    ) {
    }
}
