package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.entity.KnowledgePointPrerequisite;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 知识点目录树与前置关系纯规则校验器（无状态、可单测）。
 */
public final class KnowledgePointTreeRules {

    public static final int MAX_TREE_DEPTH = 3;
    public static final int MAX_CHAPTER_DEPTH = 2;
    public static final int MAX_ESTIMATED_MINUTES = 10080;
    public static final String PATH_SEPARATOR = " / ";

    private KnowledgePointTreeRules() {
    }

    public static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    public static String normalizeNameKey(String name) {
        if (name == null) {
            return "";
        }
        return name.trim().toLowerCase(Locale.ROOT);
    }

    public static int computeDepth(Long nodeId, Map<Long, KnowledgePoint> byId) {
        if (nodeId == null || byId == null || !byId.containsKey(nodeId)) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "节点不存在或目录结构异常");
        }
        int depth = 0;
        Set<Long> visited = new HashSet<>();
        Long cursor = nodeId;
        while (cursor != null) {
            if (!visited.add(cursor)) {
                throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "目录树存在循环层级");
            }
            KnowledgePoint current = byId.get(cursor);
            if (current == null) {
                throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "目录上级节点缺失");
            }
            depth++;
            cursor = current.getParentId();
        }
        return depth;
    }

    public static void validateCreatePlacement(KnowledgeNodeType nodeType,
                                               Long parentId,
                                               Map<Long, KnowledgePoint> byId) {
        if (nodeType == null) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "节点类型无效");
        }
        if (parentId == null) {
            return;
        }
        KnowledgePoint parent = byId != null ? byId.get(parentId) : null;
        if (parent == null) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "父章节不存在或已删除");
        }
        if (!KnowledgeNodeType.CHAPTER.name().equals(parent.getNodeType())) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "不能在知识点下创建子节点");
        }
        int targetDepth = computeDepth(parentId, byId) + 1;
        if (targetDepth > MAX_TREE_DEPTH) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "目录最多支持三级结构");
        }
        if (nodeType == KnowledgeNodeType.CHAPTER && targetDepth > MAX_CHAPTER_DEPTH) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "第三级只能创建知识点，不能创建章节");
        }
    }

    public static void validateMovePlacement(KnowledgePoint movingNode,
                                             Long targetParentId,
                                             List<KnowledgePoint> allActiveNodes) {
        if (movingNode == null || movingNode.getId() == null) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "待移动节点无效");
        }
        Map<Long, KnowledgePoint> byId = new LinkedHashMap<>();
        Map<Long, List<KnowledgePoint>> childrenByParent = new HashMap<>();
        if (allActiveNodes != null) {
            for (KnowledgePoint node : allActiveNodes) {
                if (node == null || node.getId() == null) {
                    continue;
                }
                byId.put(node.getId(), node);
                if (node.getParentId() != null) {
                    childrenByParent.computeIfAbsent(node.getParentId(), k -> new ArrayList<>()).add(node);
                }
            }
        }
        byId.putIfAbsent(movingNode.getId(), movingNode);

        int targetDepth;
        if (targetParentId == null) {
            targetDepth = 1;
        } else {
            if (Objects.equals(movingNode.getId(), targetParentId)) {
                throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "不能将节点移动到自身下方");
            }
            KnowledgePoint targetParent = byId.get(targetParentId);
            if (targetParent == null) {
                throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "目标父章节不存在或已删除");
            }
            if (!KnowledgeNodeType.CHAPTER.name().equals(targetParent.getNodeType())) {
                throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "不能将节点移动到知识点下方");
            }
            // Check targetParent is not a descendant of movingNode
            Set<Long> visitedAncestors = new HashSet<>();
            Long cursor = targetParentId;
            while (cursor != null) {
                if (!visitedAncestors.add(cursor)) {
                    throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "目录结构异常");
                }
                if (Objects.equals(cursor, movingNode.getId())) {
                    throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "不能将章节移动到自身后代节点下");
                }
                KnowledgePoint anc = byId.get(cursor);
                cursor = anc != null ? anc.getParentId() : null;
            }
            targetDepth = computeDepth(targetParentId, byId) + 1;
        }

        // Compute relative depth of the entire subtree rooted at movingNode
        int maxRelativeNodeDepth = 0;
        int maxRelativeChapterDepth = -1;
        Deque<SubtreeCursor> queue = new ArrayDeque<>();
        Set<Long> visitedSubtree = new HashSet<>();
        queue.add(new SubtreeCursor(movingNode, 0));
        visitedSubtree.add(movingNode.getId());

        while (!queue.isEmpty()) {
            SubtreeCursor cur = queue.poll();
            if (cur.relativeDepth > maxRelativeNodeDepth) {
                maxRelativeNodeDepth = cur.relativeDepth;
            }
            if (KnowledgeNodeType.CHAPTER.name().equals(cur.node.getNodeType())
                    && cur.relativeDepth > maxRelativeChapterDepth) {
                maxRelativeChapterDepth = cur.relativeDepth;
            }
            List<KnowledgePoint> children = childrenByParent.get(cur.node.getId());
            if (children != null) {
                for (KnowledgePoint child : children) {
                    if (visitedSubtree.add(child.getId())) {
                        queue.add(new SubtreeCursor(child, cur.relativeDepth + 1));
                    }
                }
            }
        }

        if (targetDepth + maxRelativeNodeDepth > MAX_TREE_DEPTH) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "移动后整棵子树超过三级目录限制");
        }
        if (maxRelativeChapterDepth >= 0 && targetDepth + maxRelativeChapterDepth > MAX_CHAPTER_DEPTH) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT, "章节节点不能移动到第三级");
        }
    }

    public static boolean wouldCreatePrerequisiteCycle(Long pointId,
                                                       Collection<Long> targetPrerequisiteIds,
                                                       Collection<KnowledgePointPrerequisite> existingEdges) {
        if (pointId == null || targetPrerequisiteIds == null || targetPrerequisiteIds.isEmpty()) {
            return false;
        }
        if (targetPrerequisiteIds.contains(pointId)) {
            return true;
        }
        Map<Long, List<Long>> adjacency = new HashMap<>();
        if (existingEdges != null) {
            for (KnowledgePointPrerequisite edge : existingEdges) {
                if (edge == null || edge.getPointId() == null || edge.getPrerequisiteId() == null) {
                    continue;
                }
                if (Objects.equals(edge.getPointId(), pointId)) {
                    // Replaced by targetPrerequisiteIds
                    continue;
                }
                adjacency.computeIfAbsent(edge.getPointId(), k -> new ArrayList<>()).add(edge.getPrerequisiteId());
            }
        }
        Deque<Long> queue = new ArrayDeque<>();
        Set<Long> visited = new HashSet<>();
        for (Long prereqId : targetPrerequisiteIds) {
            if (prereqId != null && visited.add(prereqId)) {
                queue.add(prereqId);
            }
        }
        while (!queue.isEmpty()) {
            Long current = queue.poll();
            if (Objects.equals(current, pointId)) {
                return true;
            }
            List<Long> nextList = adjacency.get(current);
            if (nextList != null) {
                for (Long next : nextList) {
                    if (Objects.equals(next, pointId)) {
                        return true;
                    }
                    if (next != null && visited.add(next)) {
                        queue.add(next);
                    }
                }
            }
        }
        return false;
    }

    public static String buildFullPath(Long nodeId, Map<Long, KnowledgePoint> byId) {
        if (nodeId == null || byId == null) {
            return "";
        }
        List<String> segments = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        Long cursor = nodeId;
        while (cursor != null && visited.add(cursor)) {
            KnowledgePoint current = byId.get(cursor);
            if (current == null) {
                break;
            }
            segments.add(current.getName());
            cursor = current.getParentId();
        }
        Collections.reverse(segments);
        return String.join(PATH_SEPARATOR, segments);
    }

    public static List<Long> reorderSiblings(List<Long> currentSiblingIds,
                                             Long movingId,
                                             int targetIndex) {
        List<Long> remaining = new ArrayList<>();
        if (currentSiblingIds != null) {
            for (Long id : currentSiblingIds) {
                if (!Objects.equals(id, movingId)) {
                    remaining.add(id);
                }
            }
        }
        int clamped = Math.max(0, Math.min(targetIndex, remaining.size()));
        remaining.add(clamped, movingId);
        return remaining;
    }

    public static String computeCreateRequestHash(String nodeType,
                                                  Long parentId,
                                                  String name,
                                                  String description,
                                                  String learningObjective,
                                                  String difficulty,
                                                  Integer estimatedMinutes,
                                                  boolean isKeyPoint) {
        StringBuilder sb = new StringBuilder();
        appendField(sb, "nodeType", nodeType);
        appendField(sb, "parentId", parentId == null ? null : String.valueOf(parentId));
        appendField(sb, "name", name);
        appendField(sb, "description", description);
        appendField(sb, "learningObjective", learningObjective);
        appendField(sb, "difficulty", difficulty);
        appendField(sb, "estimatedMinutes", estimatedMinutes == null ? null : String.valueOf(estimatedMinutes));
        appendField(sb, "isKeyPoint", String.valueOf(isKeyPoint));
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private static void appendField(StringBuilder sb, String key, String value) {
        sb.append(key).append('=');
        if (value == null) {
            sb.append("<null>");
        } else {
            sb.append(value.length()).append(':').append(value);
        }
        sb.append('|');
    }

    private record SubtreeCursor(KnowledgePoint node, int relativeDepth) {
    }
}
