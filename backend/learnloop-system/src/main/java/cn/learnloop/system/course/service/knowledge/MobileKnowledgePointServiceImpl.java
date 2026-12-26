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
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.domain.knowledge.MobileKnowledgePointDetailVO;
import cn.learnloop.system.course.domain.knowledge.MobileKnowledgePointRefVO;
import cn.learnloop.system.course.domain.knowledge.MobileKnowledgeTreeNodeVO;
import cn.learnloop.system.course.domain.knowledge.MobileKnowledgeTreeVO;
import cn.learnloop.system.course.domain.task.MobileTaskRow;
import cn.learnloop.system.course.domain.task.MobileTaskSummaryVO;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.mapper.KnowledgePointPrerequisiteMapper;
import cn.learnloop.system.course.mapper.MobileCourseTaskMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.task.MobileTaskSummaryAssembler;
import cn.learnloop.system.course.service.task.StudentTaskRules;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Mobile H5 学生端知识点只读浏览实现（Issue #76）。
 * <p>筹备中课程统一返回 403 且独立记录 {@code COURSE_ACCESS_DENIED}；
 * 仅展示本课 {@code ACTIVE} 节点与同课 {@code ACTIVE} 前置/后继引用，严禁跨课泄露。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MobileKnowledgePointServiceImpl implements IMobileKnowledgePointService {

    private static final Comparator<KnowledgePoint> SIBLING_ORDER = Comparator
            .comparing((KnowledgePoint n) -> n.getSortOrder() == null ? 0 : n.getSortOrder())
            .thenComparing(KnowledgePoint::getId);

    private final KnowledgePointMapper knowledgePointMapper;
    private final KnowledgePointPrerequisiteMapper prerequisiteMapper;
    private final MobileCourseTaskMapper mobileCourseTaskMapper;
    private final CourseAccessService courseAccessService;
    private final Clock clock;

    @Override
    public MobileKnowledgeTreeVO listKnowledgeTree(LoginUser actor,
                                                   Long courseId,
                                                   String keyword,
                                                   HttpRequestMeta meta,
                                                   String requestPath) {
        CourseAccessContext ctx = requireStudentVisibleCourse(actor, courseId, "MOBILE_LIST_KNOWLEDGE_POINTS", meta, requestPath);
        String trimmedKeyword = KnowledgePointTreeRules.trimToNull(keyword);
        if (trimmedKeyword != null && trimmedKeyword.length() > 100) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "搜索关键词不能超过 100 个字符");
        }

        List<KnowledgePoint> activeNodes;
        List<KnowledgePointPrerequisite> edges;
        try {
            activeNodes = filterActiveStatus(knowledgePointMapper.selectActiveByCourseId(courseId));
            edges = prerequisiteMapper.selectByCourseId(courseId);
        } catch (DataAccessException ex) {
            log.error("[mobile-knowledge][db error listing tree courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }

        return buildTreeVO(ctx.course(), activeNodes, edges, trimmedKeyword);
    }

    @Override
    public MobileKnowledgePointDetailVO getKnowledgePointDetail(LoginUser actor,
                                                                Long courseId,
                                                                Long pointId,
                                                                HttpRequestMeta meta,
                                                                String requestPath) {
        CourseAccessContext ctx = requireStudentVisibleCourse(actor, courseId, "MOBILE_QUERY_KNOWLEDGE_POINT", meta, requestPath);
        KnowledgePoint target;
        List<KnowledgePoint> activeNodes;
        List<KnowledgePointPrerequisite> edges;
        List<MobileTaskSummaryVO> linkedTasks = new ArrayList<>();
        try {
            target = knowledgePointMapper.selectAnyById(pointId);
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    target != null ? target.getCourseId() : null,
                    actor,
                    "KNOWLEDGE_POINT",
                    "MOBILE_QUERY_KNOWLEDGE_POINT",
                    meta,
                    requestPath
            );
            if (Boolean.TRUE.equals(target.getDeleted())
                    || !KnowledgePointStatus.ACTIVE.name().equals(target.getStatus())) {
                throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "知识点不存在或已停用");
            }
            if (!KnowledgeNodeType.POINT.name().equals(target.getNodeType())) {
                throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "请选择具体知识点查看详情");
            }
            activeNodes = filterActiveStatus(knowledgePointMapper.selectActiveByCourseId(courseId));
            edges = prerequisiteMapper.selectByCourseId(courseId);
            List<MobileTaskRow> linkedRows = mobileCourseTaskMapper.selectLinkedTasksByPointId(
                    courseId, pointId, actor.getUserId());
            if (linkedRows != null && !linkedRows.isEmpty()) {
                LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC))
                        .truncatedTo(ChronoUnit.MICROS);
                List<MobileTaskRow> sorted = new ArrayList<>(linkedRows);
                sorted.sort((a, b) -> StudentTaskRules.courseListComparator().compare(
                        MobileTaskSummaryAssembler.toOrderItem(a, nowUtc),
                        MobileTaskSummaryAssembler.toOrderItem(b, nowUtc)));
                for (MobileTaskRow row : sorted) {
                    linkedTasks.add(MobileTaskSummaryAssembler.toSummary(row, nowUtc));
                }
            }
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[mobile-knowledge][db error querying detail courseId={} pointId={} err={}]",
                    courseId, pointId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }

        return buildDetailVO(ctx.course(), target, activeNodes, edges, linkedTasks);
    }

    private CourseAccessContext requireStudentVisibleCourse(LoginUser actor,
                                                            Long courseId,
                                                            String action,
                                                            HttpRequestMeta meta,
                                                            String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.STUDENT, false, null, action);
        CourseAccessContext ctx = courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (CourseStatus.PREPARING.name().equals(ctx.course().getStatus())) {
            courseAccessService.recordAccessDenied(
                    actor, courseId, ctx.course().getCourseNo(), action,
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE, meta, requestPath, null);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        return ctx;
    }

    private static List<KnowledgePoint> filterActiveStatus(List<KnowledgePoint> rows) {
        List<KnowledgePoint> result = new ArrayList<>();
        if (rows != null) {
            for (KnowledgePoint row : rows) {
                if (row != null && !Boolean.TRUE.equals(row.getDeleted())
                        && KnowledgePointStatus.ACTIVE.name().equals(row.getStatus())) {
                    result.add(row);
                }
            }
        }
        return result;
    }

    private static MobileKnowledgeTreeVO buildTreeVO(Course course,
                                                     List<KnowledgePoint> activeNodes,
                                                     List<KnowledgePointPrerequisite> edges,
                                                     String keyword) {
        Map<Long, KnowledgePoint> byId = new LinkedHashMap<>();
        Map<Long, List<KnowledgePoint>> childrenByParent = new HashMap<>();
        int chapterCount = 0;
        int pointCount = 0;

        for (KnowledgePoint node : activeNodes) {
            byId.put(node.getId(), node);
            childrenByParent.computeIfAbsent(node.getParentId(), k -> new ArrayList<>()).add(node);
            if (KnowledgeNodeType.CHAPTER.name().equals(node.getNodeType())) {
                chapterCount++;
            } else {
                pointCount++;
            }
        }
        for (List<KnowledgePoint> siblings : childrenByParent.values()) {
            siblings.sort(SIBLING_ORDER);
        }

        // Count ONLY prerequisites whose prerequisite node is also ACTIVE in this course
        Map<Long, Integer> activePrereqCounts = new HashMap<>();
        if (edges != null) {
            for (KnowledgePointPrerequisite edge : edges) {
                if (byId.containsKey(edge.getPointId()) && byId.containsKey(edge.getPrerequisiteId())) {
                    activePrereqCounts.merge(edge.getPointId(), 1, Integer::sum);
                }
            }
        }

        String lowerKeyword = keyword != null ? keyword.toLowerCase(Locale.ROOT) : null;
        AtomicInteger matchedCounter = new AtomicInteger(0);
        List<MobileKnowledgeTreeNodeVO> rootVos = new ArrayList<>();
        List<KnowledgePoint> roots = childrenByParent.get(null);
        if (roots != null) {
            for (KnowledgePoint root : roots) {
                MobileKnowledgeTreeNodeVO vo = buildNodeRecursive(
                        root, 1, byId, childrenByParent, activePrereqCounts, lowerKeyword, matchedCounter);
                if (vo != null) {
                    rootVos.add(vo);
                }
            }
        }

        MobileKnowledgeTreeVO result = new MobileKnowledgeTreeVO();
        result.setCourseId(String.valueOf(course.getId()));
        result.setCourseStatus(course.getStatus());
        result.setReadOnly(CourseStatus.ARCHIVED.name().equals(course.getStatus()));
        result.setChapterCount(chapterCount);
        result.setPointCount(pointCount);
        result.setMatchedCount(lowerKeyword == null ? 0 : matchedCounter.get());
        result.setNodes(rootVos);
        return result;
    }

    private static MobileKnowledgeTreeNodeVO buildNodeRecursive(KnowledgePoint node,
                                                                int depth,
                                                                Map<Long, KnowledgePoint> byId,
                                                                Map<Long, List<KnowledgePoint>> childrenByParent,
                                                                Map<Long, Integer> prereqCounts,
                                                                String lowerKeyword,
                                                                AtomicInteger matchedCounter) {
        List<MobileKnowledgeTreeNodeVO> childVos = new ArrayList<>();
        List<KnowledgePoint> children = childrenByParent.get(node.getId());
        if (children != null) {
            for (KnowledgePoint child : children) {
                MobileKnowledgeTreeNodeVO childVo = buildNodeRecursive(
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

        MobileKnowledgeTreeNodeVO vo = new MobileKnowledgeTreeNodeVO();
        vo.setId(String.valueOf(node.getId()));
        vo.setParentId(node.getParentId() != null ? String.valueOf(node.getParentId()) : null);
        vo.setNodeType(node.getNodeType());
        vo.setName(node.getName());
        vo.setFullPath(KnowledgePointTreeRules.buildFullPath(node.getId(), byId));
        vo.setDepth(depth);
        vo.setSortOrder(node.getSortOrder() == null ? 0 : node.getSortOrder());
        vo.setDifficulty(node.getDifficulty());
        vo.setEstimatedMinutes(node.getEstimatedMinutes());
        vo.setKeyPoint(Boolean.TRUE.equals(node.getIsKeyPoint()));
        vo.setPrerequisiteCount(prereqCounts.getOrDefault(node.getId(), 0));
        vo.setMatched(directMatch);
        vo.setChildren(childVos);
        return vo;
    }

    private static MobileKnowledgePointDetailVO buildDetailVO(Course course,
                                                              KnowledgePoint target,
                                                              List<KnowledgePoint> activeNodes,
                                                              List<KnowledgePointPrerequisite> edges,
                                                              List<MobileTaskSummaryVO> linkedTasks) {
        Map<Long, KnowledgePoint> byId = new LinkedHashMap<>();
        for (KnowledgePoint node : activeNodes) {
            byId.put(node.getId(), node);
        }
        byId.putIfAbsent(target.getId(), target);

        List<MobileKnowledgePointRefVO> prerequisites = new ArrayList<>();
        List<MobileKnowledgePointRefVO> dependents = new ArrayList<>();
        if (edges != null) {
            for (KnowledgePointPrerequisite edge : edges) {
                if (Objects.equals(edge.getPointId(), target.getId())) {
                    KnowledgePoint p = byId.get(edge.getPrerequisiteId());
                    if (p != null) {
                        prerequisites.add(new MobileKnowledgePointRefVO(
                                String.valueOf(p.getId()),
                                p.getName(),
                                KnowledgePointTreeRules.buildFullPath(p.getId(), byId)
                        ));
                    }
                }
                if (Objects.equals(edge.getPrerequisiteId(), target.getId())) {
                    KnowledgePoint d = byId.get(edge.getPointId());
                    if (d != null) {
                        dependents.add(new MobileKnowledgePointRefVO(
                                String.valueOf(d.getId()),
                                d.getName(),
                                KnowledgePointTreeRules.buildFullPath(d.getId(), byId)
                        ));
                    }
                }
            }
        }
        prerequisites.sort(Comparator.comparing(MobileKnowledgePointRefVO::getFullPath).thenComparing(MobileKnowledgePointRefVO::getId));
        dependents.sort(Comparator.comparing(MobileKnowledgePointRefVO::getFullPath).thenComparing(MobileKnowledgePointRefVO::getId));

        MobileKnowledgePointDetailVO vo = new MobileKnowledgePointDetailVO();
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
        vo.setCourseStatus(course.getStatus());
        vo.setReadOnly(CourseStatus.ARCHIVED.name().equals(course.getStatus()));
        vo.setPrerequisites(prerequisites);
        vo.setDependents(dependents);
        vo.setLinkedTasks(linkedTasks != null ? linkedTasks : new ArrayList<>());
        return vo;
    }
}
