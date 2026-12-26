package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.entity.KnowledgePointPrerequisite;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.KnowledgeDifficulty;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.domain.knowledge.CreateKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointDetailVO;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointRefVO;
import cn.learnloop.system.course.domain.knowledge.KnowledgeTreeNodeVO;
import cn.learnloop.system.course.domain.knowledge.KnowledgeTreeQueryBO;
import cn.learnloop.system.course.domain.knowledge.KnowledgeTreeVO;
import cn.learnloop.system.course.domain.knowledge.MoveKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointPrerequisitesBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointStatusBO;
import cn.learnloop.system.course.domain.task.CourseTaskLinkedSummaryVO;
import cn.learnloop.system.course.mapper.CourseTaskKnowledgePointMapper;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.mapper.KnowledgePointPrerequisiteMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import cn.learnloop.system.system.service.UtcTimeUtils;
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
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 课程知识点目录树、前置关系与引用保护服务实现（M2.2 T05）。
 * <p>所有写操作通过 {@link CourseAccessService#lockAndRequireAccessInTx} 获取课程行锁串行化，
 * 保证树层级校验、移动重排、前置全路径无环检测与归档只读边界的强一致性。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgePointServiceImpl implements IKnowledgePointService {

    private static final EnumSet<CourseStatus> WRITABLE_COURSE_STATUSES =
            EnumSet.of(CourseStatus.PREPARING, CourseStatus.ONGOING);

    private static final Comparator<KnowledgePoint> SIBLING_ORDER = Comparator
            .comparing((KnowledgePoint n) -> n.getSortOrder() == null ? 0 : n.getSortOrder())
            .thenComparing(KnowledgePoint::getId);

    private final KnowledgePointMapper knowledgePointMapper;
    private final KnowledgePointPrerequisiteMapper prerequisiteMapper;
    private final CourseTaskKnowledgePointMapper taskKnowledgePointMapper;
    private final CourseAccessService courseAccessService;
    private final List<KnowledgePointReferenceChecker> referenceCheckers;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Override
    public KnowledgeTreeVO listKnowledgeTree(LoginUser actor,
                                             Long courseId,
                                             KnowledgeTreeQueryBO query,
                                             HttpRequestMeta meta,
                                             String requestPath) {
        CourseAccessContext ctx = courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, "LIST_KNOWLEDGE_POINTS"),
                meta,
                requestPath
        );
        String keyword = query != null ? KnowledgePointTreeRules.trimToNull(query.getKeyword()) : null;
        if (keyword != null && keyword.length() > 100) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "搜索关键词不能超过 100 个字符");
        }
        boolean includeArchived = query != null && Boolean.TRUE.equals(query.getIncludeArchived());

        List<KnowledgePoint> allNodes;
        List<KnowledgePointPrerequisite> allEdges;
        try {
            allNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
            allEdges = prerequisiteMapper.selectByCourseId(courseId);
        } catch (DataAccessException ex) {
            log.error("[knowledge][db error listing tree courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }

        return buildTreeVO(ctx.course(), allNodes, allEdges, keyword, includeArchived);
    }

    @Override
    public KnowledgePointDetailVO getKnowledgePointDetail(LoginUser actor,
                                                          Long courseId,
                                                          Long pointId,
                                                          HttpRequestMeta meta,
                                                          String requestPath) {
        CourseAccessContext ctx = courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, "QUERY_KNOWLEDGE_POINT"),
                meta,
                requestPath
        );
        KnowledgePoint target;
        List<KnowledgePoint> allNodes;
        List<KnowledgePointPrerequisite> allEdges;
        try {
            target = knowledgePointMapper.selectAnyById(pointId);
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    target != null ? target.getCourseId() : null,
                    actor,
                    "KNOWLEDGE_POINT",
                    "QUERY_KNOWLEDGE_POINT",
                    meta,
                    requestPath
            );
            if (Boolean.TRUE.equals(target.getDeleted())) {
                throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "节点不存在或已删除");
            }
            allNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
            allEdges = prerequisiteMapper.selectByCourseId(courseId);
            return buildDetailVO(ctx.course(), target, allNodes, allEdges);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[knowledge][db error querying detail courseId={} pointId={} err={}]",
                    courseId, pointId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public KnowledgePointDetailVO createKnowledgePoint(LoginUser actor,
                                                       Long courseId,
                                                       CreateKnowledgePointBO bo,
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

        NormalizedCreateRequest req = validateAndNormalizeCreate(bo);
        String requestHash = KnowledgePointTreeRules.computeCreateRequestHash(
                req.nodeType.name(),
                req.parentId,
                req.name,
                req.description,
                req.learningObjective,
                req.difficulty,
                req.estimatedMinutes,
                req.isKeyPoint
        );

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> createInTx(actor, courseId, req, idempotencyKey, requestHash, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            String hint = extractDuplicateKeyHint(ex);
            if (hint.contains("uk_knowledge_point_root_name_active")
                    || hint.contains("uk_knowledge_point_child_name_active")) {
                throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_DUPLICATE_NAME);
            }
            if (idempotencyKey != null && hint.contains("uk_knowledge_point_course_idempotency")) {
                throw new ServiceException(CourseErrorCodeConstants.COURSE_IDEMPOTENCY_CONFLICT);
            }
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_DUPLICATE_NAME);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[knowledge][db error creating node courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private KnowledgePointDetailVO createInTx(LoginUser actor,
                                              Long courseId,
                                              NormalizedCreateRequest req,
                                              String idempotencyKey,
                                              String requestHash,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITABLE_COURSE_STATUSES, "CREATE_KNOWLEDGE_POINT"),
                "course:knowledge:create",
                meta,
                requestPath
        );
        String actorKey = String.valueOf(actor.getUserId());

        if (idempotencyKey != null) {
            KnowledgePoint existingByKey = knowledgePointMapper.selectByCourseCreatorAndIdempotencyKey(
                    courseId, actorKey, idempotencyKey);
            if (existingByKey != null) {
                if (!Objects.equals(existingByKey.getCreateRequestHash(), requestHash)
                        || Boolean.TRUE.equals(existingByKey.getDeleted())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_IDEMPOTENCY_CONFLICT);
                }
                List<KnowledgePoint> allNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
                List<KnowledgePointPrerequisite> allEdges = prerequisiteMapper.selectByCourseId(courseId);
                return buildDetailVO(ctx.course(), existingByKey, allNodes, allEdges);
            }
        }

        if (req.parentId != null) {
            KnowledgePoint parentRow = knowledgePointMapper.selectAnyById(req.parentId);
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    parentRow != null ? parentRow.getCourseId() : null,
                    actor,
                    "KNOWLEDGE_POINT",
                    "CREATE_KNOWLEDGE_POINT",
                    meta,
                    requestPath
            );
            if (Boolean.TRUE.equals(parentRow.getDeleted())) {
                throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "父章节不存在或已删除");
            }
        }

        List<KnowledgePoint> allNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
        Map<Long, KnowledgePoint> byId = indexById(allNodes);
        KnowledgePointTreeRules.validateCreatePlacement(req.nodeType, req.parentId, byId);

        int duplicate = knowledgePointMapper.countActiveSiblingWithSameName(courseId, req.parentId, req.name, null);
        if (duplicate > 0) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_DUPLICATE_NAME);
        }

        int nextSortOrder = computeNextSortOrder(allNodes, req.parentId);
        LocalDateTime nowUtc = nowUtcMicros();

        KnowledgePoint entity = new KnowledgePoint();
        entity.setCourseId(courseId);
        entity.setParentId(req.parentId);
        entity.setNodeType(req.nodeType.name());
        entity.setName(req.name);
        entity.setDescription(req.description);
        entity.setLearningObjective(req.learningObjective);
        entity.setDifficulty(req.difficulty);
        entity.setEstimatedMinutes(req.estimatedMinutes);
        entity.setIsKeyPoint(req.isKeyPoint);
        entity.setSortOrder(nextSortOrder);
        entity.setStatus(KnowledgePointStatus.ACTIVE.name());
        entity.setVersion(1);
        entity.setCreateIdempotencyKey(idempotencyKey);
        entity.setCreateRequestHash(idempotencyKey != null ? requestHash : null);
        entity.setCreator(actorKey);
        entity.setCreateTime(nowUtc);
        entity.setUpdater(actorKey);
        entity.setUpdateTime(nowUtc);
        entity.setDeleted(false);
        knowledgePointMapper.insertKnowledgePoint(entity);

        List<KnowledgePoint> updatedNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
        List<KnowledgePointPrerequisite> allEdges = prerequisiteMapper.selectByCourseId(courseId);
        KnowledgePoint created = findByIdOrFallback(updatedNodes, entity.getId(), entity);
        return buildDetailVO(ctx.course(), created, updatedNodes, allEdges);
    }

    @Override
    public KnowledgePointDetailVO updateKnowledgePoint(LoginUser actor,
                                                       Long courseId,
                                                       Long pointId,
                                                       UpdateKnowledgePointBO bo,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        validateUpdateBO(bo);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                        actor,
                        courseId,
                        new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITABLE_COURSE_STATUSES, "UPDATE_KNOWLEDGE_POINT"),
                        "course:knowledge:update",
                        meta,
                        requestPath
                );
                KnowledgePoint current = loadOwnedActiveNodeInTx(
                        actor, courseId, pointId, "UPDATE_KNOWLEDGE_POINT", meta, requestPath);
                if (!Objects.equals(current.getVersion(), bo.getVersion())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                boolean isChapter = KnowledgeNodeType.CHAPTER.name().equals(current.getNodeType());
                if (isChapter) {
                    if (bo.isLearningObjectivePresent()
                            || bo.isDifficultyPresent()
                            || bo.isEstimatedMinutesPresent()
                            || bo.isKeyPointPresent()) {
                        throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "章节仅允许维护名称与说明");
                    }
                } else if (bo.isKeyPointPresent() && bo.getIsKeyPoint() == null) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "isKeyPoint 不能为空");
                }

                String mergedName = bo.isNamePresent()
                        ? KnowledgePointTreeRules.trimToNull(bo.getName())
                        : current.getName();
                if (mergedName == null) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "名称不能为空");
                }
                if (mergedName.length() > 128) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "名称不能超过 128 个字符");
                }

                String mergedDescription = bo.isDescriptionPresent()
                        ? KnowledgePointTreeRules.trimToNull(bo.getDescription())
                        : current.getDescription();
                if (mergedDescription != null && mergedDescription.length() > 2000) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "说明不能超过 2000 个字符");
                }

                String mergedObjective = isChapter
                        ? null
                        : (bo.isLearningObjectivePresent()
                                ? KnowledgePointTreeRules.trimToNull(bo.getLearningObjective())
                                : current.getLearningObjective());
                if (mergedObjective != null && mergedObjective.length() > 2000) {
                    throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学习目标不能超过 2000 个字符");
                }

                String mergedDifficulty = isChapter
                        ? null
                        : (bo.isDifficultyPresent()
                                ? validateOptionalDifficulty(bo.getDifficulty())
                                : current.getDifficulty());

                Integer mergedMinutes = isChapter
                        ? null
                        : (bo.isEstimatedMinutesPresent()
                                ? validateOptionalMinutes(bo.getEstimatedMinutes())
                                : current.getEstimatedMinutes());

                boolean mergedKeyPoint = !isChapter && (bo.isKeyPointPresent()
                        ? Boolean.TRUE.equals(bo.getIsKeyPoint())
                        : Boolean.TRUE.equals(current.getIsKeyPoint()));

                boolean unchanged = Objects.equals(mergedName, current.getName())
                        && Objects.equals(mergedDescription, current.getDescription())
                        && Objects.equals(mergedObjective, current.getLearningObjective())
                        && Objects.equals(mergedDifficulty, current.getDifficulty())
                        && Objects.equals(mergedMinutes, current.getEstimatedMinutes())
                        && mergedKeyPoint == Boolean.TRUE.equals(current.getIsKeyPoint());
                if (unchanged) {
                    List<KnowledgePoint> allNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
                    List<KnowledgePointPrerequisite> allEdges = prerequisiteMapper.selectByCourseId(courseId);
                    return buildDetailVO(ctx.course(), current, allNodes, allEdges);
                }

                int duplicate = knowledgePointMapper.countActiveSiblingWithSameName(
                        courseId, current.getParentId(), mergedName, current.getId());
                if (duplicate > 0) {
                    throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_DUPLICATE_NAME);
                }

                LocalDateTime nowUtc = nowUtcMicros();
                int updated = knowledgePointMapper.updateAttributes(
                        courseId,
                        current.getId(),
                        bo.getVersion(),
                        mergedName,
                        mergedDescription,
                        mergedObjective,
                        mergedDifficulty,
                        mergedMinutes,
                        mergedKeyPoint,
                        String.valueOf(actor.getUserId()),
                        nowUtc
                );
                if (updated != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                List<KnowledgePoint> allNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
                List<KnowledgePointPrerequisite> allEdges = prerequisiteMapper.selectByCourseId(courseId);
                KnowledgePoint latest = findByIdOrFallback(allNodes, current.getId(), current);
                return buildDetailVO(ctx.course(), latest, allNodes, allEdges);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_DUPLICATE_NAME);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[knowledge][db error updating node courseId={} pointId={} err={}]",
                    courseId, pointId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public KnowledgePointDetailVO moveKnowledgePoint(LoginUser actor,
                                                     Long courseId,
                                                     Long pointId,
                                                     MoveKnowledgePointBO bo,
                                                     HttpRequestMeta meta,
                                                     String requestPath) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        validateVersion(bo.getVersion());
        if (bo.getTargetIndex() == null || bo.getTargetIndex() < 0) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "targetIndex 必须为非负整数");
        }
        Long targetParentId = parseOptionalId(bo.getTargetParentId(), "targetParentId");

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                        actor,
                        courseId,
                        new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITABLE_COURSE_STATUSES, "MOVE_KNOWLEDGE_POINT"),
                        "course:knowledge:move",
                        meta,
                        requestPath
                );
                KnowledgePoint current = loadOwnedActiveNodeInTx(
                        actor, courseId, pointId, "MOVE_KNOWLEDGE_POINT", meta, requestPath);
                if (targetParentId != null) {
                    KnowledgePoint targetParentRow = knowledgePointMapper.selectAnyById(targetParentId);
                    courseAccessService.verifyResourceBelongsToCourse(
                            courseId,
                            targetParentRow != null ? targetParentRow.getCourseId() : null,
                            actor,
                            "KNOWLEDGE_POINT",
                            "MOVE_KNOWLEDGE_POINT",
                            meta,
                            requestPath
                    );
                    if (Boolean.TRUE.equals(targetParentRow.getDeleted())) {
                        throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "目标父章节不存在或已删除");
                    }
                }
                if (!Objects.equals(current.getVersion(), bo.getVersion())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                List<KnowledgePoint> allNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
                KnowledgePointTreeRules.validateMovePlacement(current, targetParentId, allNodes);

                Long oldParentId = current.getParentId();
                boolean crossParent = !Objects.equals(oldParentId, targetParentId);
                if (crossParent) {
                    int dup = knowledgePointMapper.countActiveSiblingWithSameName(
                            courseId, targetParentId, current.getName(), current.getId());
                    if (dup > 0) {
                        throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_DUPLICATE_NAME);
                    }
                }

                List<KnowledgePoint> targetSiblings = collectSiblings(allNodes, targetParentId);
                List<Long> targetSiblingIds = targetSiblings.stream().map(KnowledgePoint::getId).toList();
                List<Long> newTargetOrder = KnowledgePointTreeRules.reorderSiblings(
                        targetSiblingIds, current.getId(), bo.getTargetIndex());
                int newMovingSortOrder = newTargetOrder.indexOf(current.getId());
                int currentSortOrder = current.getSortOrder() == null ? 0 : current.getSortOrder();

                if (!crossParent && targetSiblingIds.equals(newTargetOrder) && newMovingSortOrder == currentSortOrder) {
                    List<KnowledgePointPrerequisite> allEdges = prerequisiteMapper.selectByCourseId(courseId);
                    return buildDetailVO(ctx.course(), current, allNodes, allEdges);
                }

                LocalDateTime nowUtc = nowUtcMicros();
                int updated = knowledgePointMapper.updatePositionAndVersion(
                        courseId,
                        current.getId(),
                        bo.getVersion(),
                        targetParentId,
                        newMovingSortOrder,
                        String.valueOf(actor.getUserId()),
                        nowUtc
                );
                if (updated != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                Map<Long, KnowledgePoint> byId = indexById(allNodes);
                applySiblingSortOrders(courseId, newTargetOrder, current.getId(), byId);

                if (crossParent) {
                    List<Long> remainingSourceIds = collectSiblings(allNodes, oldParentId).stream()
                            .map(KnowledgePoint::getId)
                            .filter(id -> !Objects.equals(id, current.getId()))
                            .toList();
                    applySiblingSortOrders(courseId, remainingSourceIds, null, byId);
                }

                List<KnowledgePoint> latestNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
                List<KnowledgePointPrerequisite> allEdges = prerequisiteMapper.selectByCourseId(courseId);
                KnowledgePoint latest = findByIdOrFallback(latestNodes, current.getId(), current);
                return buildDetailVO(ctx.course(), latest, latestNodes, allEdges);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_DUPLICATE_NAME);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[knowledge][db error moving node courseId={} pointId={} err={}]",
                    courseId, pointId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public KnowledgePointDetailVO updatePrerequisites(LoginUser actor,
                                                      Long courseId,
                                                      Long pointId,
                                                      UpdateKnowledgePointPrerequisitesBO bo,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        validateVersion(bo.getVersion());
        if (bo.getPointIds() == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "pointIds 不能为空");
        }
        Set<Long> targetPrereqIds = parseDistinctPositiveIds(bo.getPointIds(), "pointIds");

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                        actor,
                        courseId,
                        new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITABLE_COURSE_STATUSES, "UPDATE_KNOWLEDGE_PREREQUISITES"),
                        "course:knowledge:prerequisite",
                        meta,
                        requestPath
                );
                KnowledgePoint current = loadOwnedActiveNodeInTx(
                        actor, courseId, pointId, "UPDATE_KNOWLEDGE_PREREQUISITES", meta, requestPath);
                if (!KnowledgeNodeType.POINT.name().equals(current.getNodeType())) {
                    throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "仅知识点支持配置前置关系");
                }
                if (!Objects.equals(current.getVersion(), bo.getVersion())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }
                if (targetPrereqIds.contains(pointId)) {
                    throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "不能将知识点自身设为前置知识点");
                }

                Map<Long, KnowledgePoint> requestedById = new HashMap<>();
                if (!targetPrereqIds.isEmpty()) {
                    List<KnowledgePoint> foundRows = knowledgePointMapper.selectAnyByIds(targetPrereqIds);
                    for (KnowledgePoint row : foundRows) {
                        requestedById.put(row.getId(), row);
                    }
                    for (Long reqId : targetPrereqIds) {
                        KnowledgePoint row = requestedById.get(reqId);
                        courseAccessService.verifyResourceBelongsToCourse(
                                courseId,
                                row != null ? row.getCourseId() : null,
                                actor,
                                "KNOWLEDGE_POINT",
                                "UPDATE_KNOWLEDGE_PREREQUISITES",
                                meta,
                                requestPath
                        );
                        if (Boolean.TRUE.equals(row.getDeleted())) {
                            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "前置知识点不存在或已删除");
                        }
                        if (!KnowledgeNodeType.POINT.name().equals(row.getNodeType())) {
                            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "章节不能作为前置知识点");
                        }
                    }
                }

                List<KnowledgePointPrerequisite> allEdges = prerequisiteMapper.selectByCourseId(courseId);
                Set<Long> existingPrereqIds = new LinkedHashSet<>();
                for (KnowledgePointPrerequisite edge : allEdges) {
                    if (Objects.equals(edge.getPointId(), pointId)) {
                        existingPrereqIds.add(edge.getPrerequisiteId());
                    }
                }

                // 停用节点允许保留或解除既有前置关联，但禁止新增任何前置关联（两端均适用）
                boolean currentArchived = !KnowledgePointStatus.ACTIVE.name().equals(current.getStatus());
                for (Long reqId : targetPrereqIds) {
                    if (!existingPrereqIds.contains(reqId)) {
                        if (currentArchived) {
                            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "已停用的知识点不能新增前置关系");
                        }
                        KnowledgePoint targetNode = requestedById.get(reqId);
                        if (targetNode == null || !KnowledgePointStatus.ACTIVE.name().equals(targetNode.getStatus())) {
                            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "已停用的知识点不能新增为前置知识点");
                        }
                    }
                }

                if (KnowledgePointTreeRules.wouldCreatePrerequisiteCycle(pointId, targetPrereqIds, allEdges)) {
                    throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "前置关系存在直接或间接循环依赖");
                }

                if (existingPrereqIds.equals(targetPrereqIds)) {
                    List<KnowledgePoint> allNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
                    return buildDetailVO(ctx.course(), current, allNodes, allEdges);
                }

                for (Long removedId : existingPrereqIds) {
                    if (!targetPrereqIds.contains(removedId)) {
                        prerequisiteMapper.deleteEdge(courseId, pointId, removedId);
                    }
                }
                for (Long addedId : targetPrereqIds) {
                    if (!existingPrereqIds.contains(addedId)) {
                        prerequisiteMapper.insertEdge(courseId, pointId, addedId);
                    }
                }

                int bumped = knowledgePointMapper.bumpVersion(
                        courseId, pointId, bo.getVersion(), String.valueOf(actor.getUserId()), nowUtcMicros());
                if (bumped != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                List<KnowledgePoint> latestNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
                List<KnowledgePointPrerequisite> latestEdges = prerequisiteMapper.selectByCourseId(courseId);
                KnowledgePoint latest = findByIdOrFallback(latestNodes, pointId, current);
                return buildDetailVO(ctx.course(), latest, latestNodes, latestEdges);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[knowledge][db error updating prerequisites courseId={} pointId={} err={}]",
                    courseId, pointId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public KnowledgePointDetailVO updateStatus(LoginUser actor,
                                               Long courseId,
                                               Long pointId,
                                               UpdateKnowledgePointStatusBO bo,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        validateVersion(bo.getVersion());
        KnowledgePointStatus targetStatus = KnowledgePointStatus.fromCode(
                KnowledgePointTreeRules.trimToNull(bo.getStatus()));
        if (targetStatus == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "status 必须为 ACTIVE 或 ARCHIVED");
        }

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                        actor,
                        courseId,
                        new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITABLE_COURSE_STATUSES, "UPDATE_KNOWLEDGE_STATUS"),
                        "course:knowledge:status",
                        meta,
                        requestPath
                );
                KnowledgePoint current = loadOwnedActiveNodeInTx(
                        actor, courseId, pointId, "UPDATE_KNOWLEDGE_STATUS", meta, requestPath);
                if (!KnowledgeNodeType.POINT.name().equals(current.getNodeType())) {
                    throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "仅知识点支持停用或恢复");
                }
                if (!Objects.equals(current.getVersion(), bo.getVersion())) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                if (targetStatus.name().equals(current.getStatus())) {
                    List<KnowledgePoint> allNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
                    List<KnowledgePointPrerequisite> allEdges = prerequisiteMapper.selectByCourseId(courseId);
                    return buildDetailVO(ctx.course(), current, allNodes, allEdges);
                }

                int updated = knowledgePointMapper.updateStatus(
                        courseId,
                        pointId,
                        bo.getVersion(),
                        targetStatus.name(),
                        String.valueOf(actor.getUserId()),
                        nowUtcMicros()
                );
                if (updated != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                List<KnowledgePoint> latestNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
                List<KnowledgePointPrerequisite> allEdges = prerequisiteMapper.selectByCourseId(courseId);
                KnowledgePoint latest = findByIdOrFallback(latestNodes, pointId, current);
                return buildDetailVO(ctx.course(), latest, latestNodes, allEdges);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[knowledge][db error updating status courseId={} pointId={} err={}]",
                    courseId, pointId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public void deleteKnowledgePoint(LoginUser actor,
                                     Long courseId,
                                     Long pointId,
                                     Integer version,
                                     HttpRequestMeta meta,
                                     String requestPath) {
        validateVersion(version);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            tx.executeWithoutResult(status -> {
                courseAccessService.lockAndRequireAccessInTx(
                        actor,
                        courseId,
                        new CourseAccessRequirement(CourseMemberRole.TEACHER, false, WRITABLE_COURSE_STATUSES, "DELETE_KNOWLEDGE_POINT"),
                        "course:knowledge:delete",
                        meta,
                        requestPath
                );
                KnowledgePoint current = loadOwnedActiveNodeInTx(
                        actor, courseId, pointId, "DELETE_KNOWLEDGE_POINT", meta, requestPath);
                if (!Objects.equals(current.getVersion(), version)) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                for (KnowledgePointReferenceChecker checker : referenceCheckers) {
                    KnowledgePointReferenceChecker.ReferenceCheckResult res = checker.check(courseId, current);
                    if (res != null && res.blocked()) {
                        String safeMsg = (res.safeMessage() != null && !res.safeMessage().isBlank())
                                ? res.safeMessage()
                                : CourseErrorCodeConstants.KNOWLEDGE_POINT_REFERENCED.msg();
                        throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_REFERENCED, safeMsg);
                    }
                }

                int deleted = knowledgePointMapper.softDelete(
                        courseId,
                        pointId,
                        version,
                        String.valueOf(actor.getUserId()),
                        nowUtcMicros()
                );
                if (deleted != 1) {
                    throw new ServiceException(CourseErrorCodeConstants.COURSE_VERSION_CONFLICT);
                }

                List<KnowledgePoint> remainingNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
                Map<Long, KnowledgePoint> byId = indexById(remainingNodes);
                List<Long> remainingSiblingIds = collectSiblings(remainingNodes, current.getParentId()).stream()
                        .map(KnowledgePoint::getId)
                        .toList();
                applySiblingSortOrders(courseId, remainingSiblingIds, null, byId);
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[knowledge][db error deleting node courseId={} pointId={} err={}]",
                    courseId, pointId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private KnowledgePoint loadOwnedActiveNodeInTx(LoginUser actor,
                                                   Long courseId,
                                                   Long pointId,
                                                   String action,
                                                   HttpRequestMeta meta,
                                                   String requestPath) {
        KnowledgePoint node = knowledgePointMapper.selectAnyById(pointId);
        courseAccessService.verifyResourceBelongsToCourse(
                courseId,
                node != null ? node.getCourseId() : null,
                actor,
                "KNOWLEDGE_POINT",
                action,
                meta,
                requestPath
        );
        if (Boolean.TRUE.equals(node.getDeleted())) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "节点不存在或已删除");
        }
        return node;
    }

    private KnowledgeTreeVO buildTreeVO(Course course,
                                        List<KnowledgePoint> allNodes,
                                        List<KnowledgePointPrerequisite> allEdges,
                                        String keyword,
                                        boolean includeArchived) {
        Map<Long, KnowledgePoint> byId = indexById(allNodes);
        Map<Long, Integer> prereqCounts = new HashMap<>();
        if (allEdges != null) {
            for (KnowledgePointPrerequisite edge : allEdges) {
                prereqCounts.merge(edge.getPointId(), 1, Integer::sum);
            }
        }

        int chapterCount = 0;
        int pointCount = 0;
        int archivedCount = 0;
        Map<Long, List<KnowledgePoint>> childrenByParent = new HashMap<>();
        List<KnowledgePoint> roots = new ArrayList<>();

        for (KnowledgePoint node : allNodes) {
            boolean isChapter = KnowledgeNodeType.CHAPTER.name().equals(node.getNodeType());
            boolean isArchived = KnowledgePointStatus.ARCHIVED.name().equals(node.getStatus());
            if (isChapter) {
                chapterCount++;
            } else {
                pointCount++;
                if (isArchived) {
                    archivedCount++;
                }
            }
            if (!includeArchived && isArchived) {
                continue;
            }
            if (node.getParentId() == null) {
                roots.add(node);
            } else {
                childrenByParent.computeIfAbsent(node.getParentId(), k -> new ArrayList<>()).add(node);
            }
        }

        roots.sort(SIBLING_ORDER);
        childrenByParent.values().forEach(list -> list.sort(SIBLING_ORDER));

        String lowerKeyword = keyword != null ? keyword.toLowerCase(Locale.ROOT) : null;
        AtomicInteger matchedCounter = new AtomicInteger(0);
        List<KnowledgeTreeNodeVO> rootVos = new ArrayList<>();
        for (KnowledgePoint root : roots) {
            KnowledgeTreeNodeVO vo = buildTreeNodeRecursive(
                    root, 1, byId, childrenByParent, prereqCounts, lowerKeyword, matchedCounter);
            if (vo != null) {
                rootVos.add(vo);
            }
        }

        KnowledgeTreeVO tree = new KnowledgeTreeVO();
        tree.setCourseId(String.valueOf(course.getId()));
        tree.setCourseStatus(course.getStatus());
        tree.setWritable(!CourseStatus.ARCHIVED.name().equals(course.getStatus()));
        tree.setTotalCount(allNodes.size());
        tree.setChapterCount(chapterCount);
        tree.setPointCount(pointCount);
        tree.setArchivedCount(archivedCount);
        tree.setMatchedCount(lowerKeyword != null ? matchedCounter.get() : 0);
        tree.setNodes(rootVos);
        return tree;
    }

    private KnowledgeTreeNodeVO buildTreeNodeRecursive(KnowledgePoint node,
                                                       int depth,
                                                       Map<Long, KnowledgePoint> byId,
                                                       Map<Long, List<KnowledgePoint>> childrenByParent,
                                                       Map<Long, Integer> prereqCounts,
                                                       String lowerKeyword,
                                                       AtomicInteger matchedCounter) {
        List<KnowledgeTreeNodeVO> childVos = new ArrayList<>();
        List<KnowledgePoint> children = childrenByParent.get(node.getId());
        if (children != null) {
            for (KnowledgePoint child : children) {
                KnowledgeTreeNodeVO childVo = buildTreeNodeRecursive(
                        child, depth + 1, byId, childrenByParent, prereqCounts, lowerKeyword, matchedCounter);
                if (childVo != null) {
                    childVos.add(childVo);
                }
            }
        }

        boolean directMatch = lowerKeyword != null
                && node.getName() != null
                && node.getName().toLowerCase(Locale.ROOT).contains(lowerKeyword);
        if (lowerKeyword != null && !directMatch && childVos.isEmpty()) {
            return null;
        }
        if (directMatch) {
            matchedCounter.incrementAndGet();
        }

        KnowledgeTreeNodeVO vo = new KnowledgeTreeNodeVO();
        vo.setId(String.valueOf(node.getId()));
        vo.setParentId(node.getParentId() != null ? String.valueOf(node.getParentId()) : null);
        vo.setNodeType(node.getNodeType());
        vo.setName(node.getName());
        vo.setFullPath(KnowledgePointTreeRules.buildFullPath(node.getId(), byId));
        vo.setDepth(depth);
        vo.setSortOrder(node.getSortOrder() == null ? 0 : node.getSortOrder());
        vo.setStatus(node.getStatus());
        vo.setDifficulty(node.getDifficulty());
        vo.setEstimatedMinutes(node.getEstimatedMinutes());
        vo.setKeyPoint(Boolean.TRUE.equals(node.getIsKeyPoint()));
        vo.setPrerequisiteCount(prereqCounts.getOrDefault(node.getId(), 0));
        vo.setVersion(node.getVersion() == null ? 1 : node.getVersion());
        vo.setMatched(directMatch);
        vo.setChildren(childVos);
        return vo;
    }

    private KnowledgePointDetailVO buildDetailVO(Course course,
                                                 KnowledgePoint target,
                                                 List<KnowledgePoint> allNodes,
                                                 List<KnowledgePointPrerequisite> allEdges) {
        Map<Long, KnowledgePoint> byId = indexById(allNodes);
        byId.putIfAbsent(target.getId(), target);

        List<KnowledgePointRefVO> prerequisites = new ArrayList<>();
        List<KnowledgePointRefVO> dependents = new ArrayList<>();
        if (allEdges != null) {
            for (KnowledgePointPrerequisite edge : allEdges) {
                if (Objects.equals(edge.getPointId(), target.getId())) {
                    KnowledgePoint p = byId.get(edge.getPrerequisiteId());
                    if (p != null) {
                        prerequisites.add(toRefVO(p, byId));
                    }
                }
                if (Objects.equals(edge.getPrerequisiteId(), target.getId())) {
                    KnowledgePoint d = byId.get(edge.getPointId());
                    if (d != null) {
                        dependents.add(toRefVO(d, byId));
                    }
                }
            }
        }
        prerequisites.sort(Comparator.comparing(KnowledgePointRefVO::getFullPath).thenComparing(KnowledgePointRefVO::getId));
        dependents.sort(Comparator.comparing(KnowledgePointRefVO::getFullPath).thenComparing(KnowledgePointRefVO::getId));

        String deleteBlockedReason = null;
        for (KnowledgePointReferenceChecker checker : referenceCheckers) {
            KnowledgePointReferenceChecker.ReferenceCheckResult res = checker.check(course.getId(), target);
            if (res != null && res.blocked()) {
                deleteBlockedReason = res.safeMessage();
                break;
            }
        }

        boolean writable = !CourseStatus.ARCHIVED.name().equals(course.getStatus());
        boolean isPoint = KnowledgeNodeType.POINT.name().equals(target.getNodeType());
        boolean isActive = KnowledgePointStatus.ACTIVE.name().equals(target.getStatus());

        KnowledgePointDetailVO vo = new KnowledgePointDetailVO();
        vo.setId(String.valueOf(target.getId()));
        vo.setCourseId(String.valueOf(target.getCourseId()));
        vo.setParentId(target.getParentId() != null ? String.valueOf(target.getParentId()) : null);
        vo.setNodeType(target.getNodeType());
        vo.setName(target.getName());
        vo.setFullPath(KnowledgePointTreeRules.buildFullPath(target.getId(), byId));
        vo.setDepth(KnowledgePointTreeRules.computeDepth(target.getId(), byId));
        vo.setDescription(target.getDescription());
        vo.setLearningObjective(target.getLearningObjective());
        vo.setDifficulty(target.getDifficulty());
        vo.setEstimatedMinutes(target.getEstimatedMinutes());
        vo.setKeyPoint(Boolean.TRUE.equals(target.getIsKeyPoint()));
        vo.setSortOrder(target.getSortOrder() == null ? 0 : target.getSortOrder());
        vo.setStatus(target.getStatus());
        vo.setVersion(target.getVersion() == null ? 1 : target.getVersion());
        vo.setCreateTime(UtcTimeUtils.formatUtc(target.getCreateTime()));
        vo.setUpdateTime(UtcTimeUtils.formatUtc(target.getUpdateTime()));
        vo.setPrerequisites(prerequisites);
        vo.setDependents(dependents);
        List<CourseTaskLinkedSummaryVO> linkedTasks = isPoint
                ? taskKnowledgePointMapper.selectLinkedTaskSummaries(course.getId(), target.getId())
                : List.of();
        vo.setLinkedTasks(linkedTasks != null ? linkedTasks : List.of());
        vo.setCapabilities(new KnowledgePointDetailVO.Capabilities(true));
        vo.setDeleteBlockedReason(deleteBlockedReason);
        vo.setAllowedActions(new KnowledgePointDetailVO.AllowedActions(
                writable,
                writable,
                writable && isPoint,
                writable && isPoint && isActive,
                writable && isPoint && !isActive,
                writable && deleteBlockedReason == null
        ));
        return vo;
    }

    private static KnowledgePointRefVO toRefVO(KnowledgePoint node, Map<Long, KnowledgePoint> byId) {
        return new KnowledgePointRefVO(
                String.valueOf(node.getId()),
                node.getName(),
                KnowledgePointTreeRules.buildFullPath(node.getId(), byId),
                node.getStatus()
        );
    }

    private NormalizedCreateRequest validateAndNormalizeCreate(CreateKnowledgePointBO bo) {
        KnowledgeNodeType nodeType = KnowledgeNodeType.fromCode(KnowledgePointTreeRules.trimToNull(bo.getNodeType()));
        if (nodeType == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "nodeType 必须为 CHAPTER 或 POINT");
        }
        Long parentId = parseOptionalId(bo.getParentId(), "parentId");
        String name = KnowledgePointTreeRules.trimToNull(bo.getName());
        if (name == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "名称不能为空");
        }
        if (name.length() > 128) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "名称不能超过 128 个字符");
        }
        String description = KnowledgePointTreeRules.trimToNull(bo.getDescription());
        if (description != null && description.length() > 2000) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "说明不能超过 2000 个字符");
        }
        String learningObjective = KnowledgePointTreeRules.trimToNull(bo.getLearningObjective());
        if (learningObjective != null && learningObjective.length() > 2000) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "学习目标不能超过 2000 个字符");
        }
        String difficulty = validateOptionalDifficulty(bo.getDifficulty());
        Integer estimatedMinutes = validateOptionalMinutes(bo.getEstimatedMinutes());
        boolean isKeyPoint = Boolean.TRUE.equals(bo.getIsKeyPoint());

        if (nodeType == KnowledgeNodeType.CHAPTER) {
            if (learningObjective != null || difficulty != null || estimatedMinutes != null || isKeyPoint) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "章节仅允许维护名称、说明、所属章节与排序");
            }
        }
        return new NormalizedCreateRequest(
                nodeType, parentId, name, description, learningObjective, difficulty, estimatedMinutes, isKeyPoint);
    }

    private void validateUpdateBO(UpdateKnowledgePointBO bo) {
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        validateVersion(bo.getVersion());
        if (!bo.hasAnyMutableField()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "至少需要提交一个可修改字段");
        }
    }

    private static void validateVersion(Integer version) {
        if (version == null || version < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "version 必须为正整数");
        }
    }

    private static String validateOptionalDifficulty(String raw) {
        String trimmed = KnowledgePointTreeRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        KnowledgeDifficulty parsed = KnowledgeDifficulty.fromCode(trimmed);
        if (parsed == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "difficulty 必须为 BASIC、INTERMEDIATE 或 CHALLENGE");
        }
        return parsed.name();
    }

    private static Integer validateOptionalMinutes(Integer minutes) {
        if (minutes == null) {
            return null;
        }
        if (minutes < 1 || minutes > KnowledgePointTreeRules.MAX_ESTIMATED_MINUTES) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "预计学习时长须在 1 到 10080 分钟之间");
        }
        return minutes;
    }

    private static Long parseOptionalId(String raw, String fieldName) {
        String trimmed = KnowledgePointTreeRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        return parsePositiveId(trimmed, fieldName);
    }

    private static Long parsePositiveId(String raw, String fieldName) {
        if (raw == null || !raw.matches("^[1-9][0-9]{0,18}$")) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, fieldName + " 格式无效");
        }
        try {
            long val = Long.parseLong(raw);
            if (val <= 0L) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, fieldName + " 必须为正整数");
            }
            return val;
        } catch (NumberFormatException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, fieldName + " 格式无效");
        }
    }

    private static Set<Long> parseDistinctPositiveIds(List<String> rawIds, String fieldName) {
        Set<Long> result = new LinkedHashSet<>();
        for (String item : rawIds) {
            Long id = parsePositiveId(item != null ? item.trim() : null, fieldName);
            if (!result.add(id)) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, fieldName + " 包含重复节点 ID");
            }
        }
        return result;
    }

    private static Map<Long, KnowledgePoint> indexById(List<KnowledgePoint> nodes) {
        Map<Long, KnowledgePoint> map = new LinkedHashMap<>();
        if (nodes != null) {
            for (KnowledgePoint node : nodes) {
                map.put(node.getId(), node);
            }
        }
        return map;
    }

    private static List<KnowledgePoint> collectSiblings(List<KnowledgePoint> nodes, Long parentId) {
        List<KnowledgePoint> result = new ArrayList<>();
        for (KnowledgePoint node : nodes) {
            if (Objects.equals(node.getParentId(), parentId)) {
                result.add(node);
            }
        }
        result.sort(SIBLING_ORDER);
        return result;
    }

    private static int computeNextSortOrder(List<KnowledgePoint> nodes, Long parentId) {
        int maxOrder = -1;
        for (KnowledgePoint node : nodes) {
            if (Objects.equals(node.getParentId(), parentId)) {
                int so = node.getSortOrder() == null ? 0 : node.getSortOrder();
                if (so > maxOrder) {
                    maxOrder = so;
                }
            }
        }
        return maxOrder + 1;
    }

    private void applySiblingSortOrders(Long courseId,
                                        List<Long> orderedIds,
                                        Long skipNodeId,
                                        Map<Long, KnowledgePoint> byId) {
        for (int i = 0; i < orderedIds.size(); i++) {
            Long id = orderedIds.get(i);
            if (Objects.equals(id, skipNodeId)) {
                continue;
            }
            KnowledgePoint existing = byId.get(id);
            if (existing == null || !Objects.equals(existing.getSortOrder(), i)) {
                knowledgePointMapper.updateSortOrderOnly(courseId, id, i);
            }
        }
    }

    private static KnowledgePoint findByIdOrFallback(List<KnowledgePoint> nodes, Long id, KnowledgePoint fallback) {
        for (KnowledgePoint node : nodes) {
            if (Objects.equals(node.getId(), id)) {
                return node;
            }
        }
        return fallback;
    }

    private LocalDateTime nowUtcMicros() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    private static String extractDuplicateKeyHint(DuplicateKeyException ex) {
        StringBuilder sb = new StringBuilder();
        Throwable cur = ex;
        while (cur != null) {
            if (cur.getMessage() != null) {
                sb.append(cur.getMessage()).append(' ');
            }
            cur = cur.getCause();
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    private record NormalizedCreateRequest(
            KnowledgeNodeType nodeType,
            Long parentId,
            String name,
            String description,
            String learningObjective,
            String difficulty,
            Integer estimatedMinutes,
            boolean isKeyPoint
    ) {
    }
}
