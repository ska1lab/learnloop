package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointImportPreviewVO;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointImportPreviewVO.PreviewNode;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointImportPreviewVO.RowIssue;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointImportPreviewVO.SkippedRow;
import cn.learnloop.system.course.service.knowledge.KnowledgePointImportWorkbook.ParsedRow;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 知识点 Excel 导入规划器（纯函数，无状态）：
 * <ul>
 *     <li>计算文件内容 SHA-256 与课程当前目录快照 {@code catalogVersion}</li>
 *     <li>以 HMAC-SHA256 域分离前缀生成并常量时间校验 {@code previewVersion}</li>
 *     <li>按规范化路径识别已有章节、规划创建缺失章节、跳过已有知识点不覆盖、检出整批冲突</li>
 * </ul>
 */
public final class KnowledgePointImportPlanner {

    private static final String PREVIEW_DOMAIN = "learnloop:kp-import-preview:v1|";
    private static final String PREVIEW_PREFIX = "v1.";
    private static final String ROOT_KEY = "<ROOT>";

    public record PlannedChapter(
            String key,
            String parentKey,
            String name,
            int depth,
            Long existingId
    ) {
        public boolean isNew() {
            return existingId == null;
        }
    }

    public record PlannedPoint(
            int rowNumber,
            String parentKey,
            String name,
            String fullPath,
            String difficulty,
            Integer estimatedMinutes,
            boolean isKeyPoint
    ) {
    }

    public record ImportPlan(
            int totalRows,
            int newChapterCount,
            int newPointCount,
            int skipCount,
            int errorCount,
            boolean canCommit,
            List<RowIssue> errors,
            List<SkippedRow> skippedRows,
            List<PreviewNode> previewTree,
            List<PlannedChapter> newChapters,
            List<PlannedPoint> newPoints
    ) {
    }

    private static final class MutableNode {
        final String key;
        final String nodeType;
        final String name;
        final String fullPath;
        final int depth;
        String action; // EXISTING / CREATE / SKIP
        final String existingId;
        final String existingStatus;
        final String difficulty;
        final Integer estimatedMinutes;
        final boolean isKeyPoint;
        final Map<String, MutableNode> children = new LinkedHashMap<>();

        MutableNode(String key,
                    String nodeType,
                    String name,
                    String fullPath,
                    int depth,
                    String action,
                    String existingId,
                    String existingStatus,
                    String difficulty,
                    Integer estimatedMinutes,
                    boolean isKeyPoint) {
            this.key = key;
            this.nodeType = nodeType;
            this.name = name;
            this.fullPath = fullPath;
            this.depth = depth;
            this.action = action;
            this.existingId = existingId;
            this.existingStatus = existingStatus;
            this.difficulty = difficulty;
            this.estimatedMinutes = estimatedMinutes;
            this.isKeyPoint = isKeyPoint;
        }

        PreviewNode toVO() {
            PreviewNode vo = new PreviewNode();
            vo.setNodeType(nodeType);
            vo.setName(name);
            vo.setFullPath(fullPath);
            vo.setDepth(depth);
            vo.setAction(action);
            vo.setExistingId(existingId);
            vo.setExistingStatus(existingStatus);
            vo.setDifficulty(difficulty);
            vo.setEstimatedMinutes(estimatedMinutes);
            vo.setKeyPoint(isKeyPoint);
            List<PreviewNode> childVos = new ArrayList<>(children.size());
            for (MutableNode child : children.values()) {
                childVos.add(child.toVO());
            }
            vo.setChildren(childVos);
            return vo;
        }
    }

    private KnowledgePointImportPlanner() {
    }

    public static String computeFileHash(byte[] fileBytes) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(fileBytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static String computeCatalogVersion(Course course, List<KnowledgePoint> activeNodes) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("course:").append(course != null ? course.getId() : "null")
                .append("|status:").append(course != null ? course.getStatus() : "null")
                .append('|');
        List<KnowledgePoint> sorted = new ArrayList<>();
        if (activeNodes != null) {
            for (KnowledgePoint node : activeNodes) {
                if (node != null && !Boolean.TRUE.equals(node.getDeleted())) {
                    sorted.add(node);
                }
            }
        }
        sorted.sort(Comparator.comparing(KnowledgePoint::getId, Comparator.nullsFirst(Long::compareTo)));
        for (KnowledgePoint node : sorted) {
            sb.append(node.getId()).append(',')
                    .append(node.getParentId()).append(',')
                    .append(node.getNodeType()).append(',')
                    .append(node.getName() == null ? 0 : node.getName().length()).append(':')
                    .append(node.getName() == null ? "" : node.getName()).append(',')
                    .append(node.getStatus()).append(',')
                    .append(node.getSortOrder()).append(',')
                    .append(node.getVersion()).append(';');
        }
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(sb.toString().getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    public static String computePreviewVersion(String secret,
                                               Long actorUserId,
                                               Long courseId,
                                               String fileHash,
                                               String catalogVersion) {
        if (secret == null || secret.isBlank()) {
            throw new IllegalStateException("Preview HMAC secret must not be blank");
        }
        String payload = PREVIEW_DOMAIN
                + actorUserId + '|'
                + courseId + '|'
                + fileHash + '|'
                + catalogVersion;
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] sig = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
            return PREVIEW_PREFIX + HexFormat.of().formatHex(sig);
        } catch (GeneralSecurityException ex) {
            throw new IllegalStateException("HMAC-SHA256 unavailable", ex);
        }
    }

    public static boolean matchesPreviewVersion(String expected, String submitted) {
        if (expected == null || submitted == null || submitted.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                submitted.strip().getBytes(StandardCharsets.UTF_8)
        );
    }

    public static ImportPlan plan(Course course,
                                  List<KnowledgePoint> activeNodes,
                                  List<ParsedRow> rows) {
        Map<Long, KnowledgePoint> byId = new LinkedHashMap<>();
        if (activeNodes != null) {
            for (KnowledgePoint node : activeNodes) {
                if (node != null && node.getId() != null && !Boolean.TRUE.equals(node.getDeleted())) {
                    byId.put(node.getId(), node);
                }
            }
        }

        // Index existing children by (parentKey, normalizedName)
        Map<String, KnowledgePoint> existingByPathKey = new LinkedHashMap<>();
        Map<String, MutableNode> rootPreviewNodes = new LinkedHashMap<>();
        Map<String, MutableNode> previewNodesByKey = new LinkedHashMap<>();

        List<KnowledgePoint> orderedExisting = new ArrayList<>(byId.values());
        orderedExisting.sort(Comparator
                .comparing((KnowledgePoint n) -> KnowledgePointTreeRules.computeDepth(n.getId(), byId))
                .thenComparing(n -> n.getSortOrder() == null ? 0 : n.getSortOrder())
                .thenComparing(KnowledgePoint::getId));

        Map<Long, String> existingNodeKeys = new HashMap<>();
        for (KnowledgePoint node : orderedExisting) {
            String parentKey = node.getParentId() == null
                    ? ROOT_KEY
                    : existingNodeKeys.getOrDefault(node.getParentId(), ROOT_KEY);
            String normName = KnowledgePointTreeRules.normalizeNameKey(node.getName());
            String pathKey = childKey(parentKey, normName);
            existingNodeKeys.put(node.getId(), pathKey);
            existingByPathKey.put(pathKey, node);

            int depth = KnowledgePointTreeRules.computeDepth(node.getId(), byId);
            String fullPath = KnowledgePointTreeRules.buildFullPath(node.getId(), byId);
            MutableNode mNode = new MutableNode(
                    pathKey,
                    node.getNodeType(),
                    node.getName(),
                    fullPath,
                    depth,
                    "EXISTING",
                    String.valueOf(node.getId()),
                    node.getStatus(),
                    node.getDifficulty(),
                    node.getEstimatedMinutes(),
                    Boolean.TRUE.equals(node.getIsKeyPoint())
            );
            previewNodesByKey.put(pathKey, mNode);
            if (ROOT_KEY.equals(parentKey)) {
                rootPreviewNodes.put(pathKey, mNode);
            } else {
                MutableNode parentPreview = previewNodesByKey.get(parentKey);
                if (parentPreview != null) {
                    parentPreview.children.put(pathKey, mNode);
                }
            }
        }

        List<RowIssue> errors = new ArrayList<>();
        List<SkippedRow> skippedRows = new ArrayList<>();
        List<PlannedChapter> newChapters = new ArrayList<>();
        List<PlannedPoint> newPoints = new ArrayList<>();

        Map<String, String> plannedNodeTypeByKey = new LinkedHashMap<>();
        for (Map.Entry<String, KnowledgePoint> entry : existingByPathKey.entrySet()) {
            plannedNodeTypeByKey.put(entry.getKey(), entry.getValue().getNodeType());
        }
        Map<String, Integer> seenNewPointRowByKey = new HashMap<>();
        Map<String, Integer> seenSkippedPointRowByKey = new HashMap<>();

        for (ParsedRow row : rows) {
            if (row.formatError() != null) {
                errors.add(new RowIssue(row.rowNumber(), row.errorField(), row.errorCode(), row.formatError()));
                continue;
            }

            String parentKey = ROOT_KEY;
            String parentPath = "";

            // Pre-validate chapter/point collisions before mutating previewTree or newChapters
            String ch1Key = null;
            String ch1Path = null;
            boolean createCh1 = false;
            if (row.level1Chapter() != null) {
                String ch1Norm = KnowledgePointTreeRules.normalizeNameKey(row.level1Chapter());
                ch1Key = childKey(ROOT_KEY, ch1Norm);
                ch1Path = row.level1Chapter();
                String existingCh1Type = plannedNodeTypeByKey.get(ch1Key);
                if (KnowledgeNodeType.POINT.name().equals(existingCh1Type)) {
                    errors.add(new RowIssue(row.rowNumber(), "level1Chapter", "CHAPTER_PATH_IS_POINT",
                            "一级章节“" + ch1Path + "”与已有或待创建的根层知识点同名"));
                    continue;
                }
                createCh1 = existingCh1Type == null;
                parentKey = ch1Key;
                parentPath = ch1Path;
            }

            String ch2Key = null;
            String ch2Path = null;
            boolean createCh2 = false;
            if (row.level2Chapter() != null) {
                String ch2Norm = KnowledgePointTreeRules.normalizeNameKey(row.level2Chapter());
                ch2Key = childKey(parentKey, ch2Norm);
                ch2Path = parentPath + KnowledgePointTreeRules.PATH_SEPARATOR + row.level2Chapter();
                String existingCh2Type = plannedNodeTypeByKey.get(ch2Key);
                if (KnowledgeNodeType.POINT.name().equals(existingCh2Type)) {
                    errors.add(new RowIssue(row.rowNumber(), "level2Chapter", "CHAPTER_PATH_IS_POINT",
                            "二级章节“" + ch2Path + "”与已有或待创建的知识点同名"));
                    continue;
                }
                createCh2 = existingCh2Type == null;
                parentKey = ch2Key;
                parentPath = ch2Path;
            }

            String pointNorm = KnowledgePointTreeRules.normalizeNameKey(row.pointName());
            String pointKey = childKey(parentKey, pointNorm);
            String fullPath = parentPath.isEmpty()
                    ? row.pointName()
                    : parentPath + KnowledgePointTreeRules.PATH_SEPARATOR + row.pointName();
            int depth = row.level1Chapter() == null ? 1 : (row.level2Chapter() == null ? 2 : 3);

            String existingType = plannedNodeTypeByKey.get(pointKey);
            if (KnowledgeNodeType.CHAPTER.name().equals(existingType)) {
                errors.add(new RowIssue(row.rowNumber(), "pointName", "POINT_PATH_IS_CHAPTER",
                        "知识点“" + fullPath + "”与同层级已有或待创建的章节同名"));
                continue;
            }

            KnowledgePoint existingNode = existingByPathKey.get(pointKey);
            if (existingNode != null) {
                Integer prevSkipRow = seenSkippedPointRowByKey.putIfAbsent(pointKey, row.rowNumber());
                if (prevSkipRow != null) {
                    errors.add(new RowIssue(row.rowNumber(), "pointName", "DUPLICATE_PATH_IN_FILE",
                            "第 " + row.rowNumber() + " 行与第 " + prevSkipRow + " 行知识点路径重复：" + fullPath));
                    continue;
                }
                boolean archived = KnowledgePointStatus.ARCHIVED.name().equals(existingNode.getStatus());
                String reasonCode = archived ? "POINT_ALREADY_EXISTS_ARCHIVED" : "POINT_ALREADY_EXISTS";
                String message = archived
                        ? "同路径知识点已存在（已停用），跳过且不覆盖或自动恢复"
                        : "同路径知识点已存在，跳过且不覆盖原内容";
                skippedRows.add(new SkippedRow(row.rowNumber(), fullPath, reasonCode, message));
                MutableNode existingPreview = previewNodesByKey.get(pointKey);
                if (existingPreview != null) {
                    existingPreview.action = "SKIP";
                }
                continue;
            }

            Integer prevNewRow = seenNewPointRowByKey.putIfAbsent(pointKey, row.rowNumber());
            if (prevNewRow != null) {
                errors.add(new RowIssue(row.rowNumber(), "pointName", "DUPLICATE_PATH_IN_FILE",
                        "第 " + row.rowNumber() + " 行与第 " + prevNewRow + " 行知识点路径重复：" + fullPath));
                continue;
            }

            // Row passed all validations: commit planned chapters and point to plan + previewTree
            if (createCh1 && ch1Key != null) {
                plannedNodeTypeByKey.put(ch1Key, KnowledgeNodeType.CHAPTER.name());
                newChapters.add(new PlannedChapter(ch1Key, ROOT_KEY, row.level1Chapter(), 1, null));
                MutableNode mNode = new MutableNode(
                        ch1Key, KnowledgeNodeType.CHAPTER.name(), row.level1Chapter(), ch1Path, 1,
                        "CREATE", null, KnowledgePointStatus.ACTIVE.name(), null, null, false);
                previewNodesByKey.put(ch1Key, mNode);
                rootPreviewNodes.put(ch1Key, mNode);
            }
            if (createCh2 && ch2Key != null && ch1Key != null) {
                plannedNodeTypeByKey.put(ch2Key, KnowledgeNodeType.CHAPTER.name());
                newChapters.add(new PlannedChapter(ch2Key, ch1Key, row.level2Chapter(), 2, null));
                MutableNode mNode = new MutableNode(
                        ch2Key, KnowledgeNodeType.CHAPTER.name(), row.level2Chapter(), ch2Path, 2,
                        "CREATE", null, KnowledgePointStatus.ACTIVE.name(), null, null, false);
                previewNodesByKey.put(ch2Key, mNode);
                MutableNode parentPreview = previewNodesByKey.get(ch1Key);
                if (parentPreview != null) {
                    parentPreview.children.put(ch2Key, mNode);
                }
            }

            plannedNodeTypeByKey.put(pointKey, KnowledgeNodeType.POINT.name());
            newPoints.add(new PlannedPoint(
                    row.rowNumber(),
                    parentKey,
                    row.pointName(),
                    fullPath,
                    row.difficulty(),
                    row.estimatedMinutes(),
                    row.isKeyPoint()
            ));
            MutableNode mNode = new MutableNode(
                    pointKey,
                    KnowledgeNodeType.POINT.name(),
                    row.pointName(),
                    fullPath,
                    depth,
                    "CREATE",
                    null,
                    KnowledgePointStatus.ACTIVE.name(),
                    row.difficulty(),
                    row.estimatedMinutes(),
                    row.isKeyPoint()
            );
            previewNodesByKey.put(pointKey, mNode);
            if (ROOT_KEY.equals(parentKey)) {
                rootPreviewNodes.put(pointKey, mNode);
            } else {
                MutableNode parentPreview = previewNodesByKey.get(parentKey);
                if (parentPreview != null) {
                    parentPreview.children.put(pointKey, mNode);
                }
            }
        }

        List<PreviewNode> tree = new ArrayList<>(rootPreviewNodes.size());
        for (MutableNode node : rootPreviewNodes.values()) {
            tree.add(node.toVO());
        }

        boolean canCommit = errors.isEmpty();
        return new ImportPlan(
                rows.size(),
                newChapters.size(),
                newPoints.size(),
                skippedRows.size(),
                errors.size(),
                canCommit,
                errors,
                skippedRows,
                tree,
                newChapters,
                newPoints
        );
    }

    public static String rootKey() {
        return ROOT_KEY;
    }

    public static String pathKey(String parentKey, String normalizedName) {
        return parentKey + "/" + normalizedName.length() + ":" + normalizedName;
    }

    public static Map<String, Long> buildExistingPathKeyToIdMap(List<KnowledgePoint> activeNodes) {
        Map<Long, KnowledgePoint> byId = new LinkedHashMap<>();
        if (activeNodes != null) {
            for (KnowledgePoint node : activeNodes) {
                if (node != null && node.getId() != null && !Boolean.TRUE.equals(node.getDeleted())) {
                    byId.put(node.getId(), node);
                }
            }
        }
        List<KnowledgePoint> ordered = new ArrayList<>(byId.values());
        ordered.sort(Comparator.comparingInt(n -> KnowledgePointTreeRules.computeDepth(n.getId(), byId)));

        Map<Long, String> keyById = new HashMap<>();
        Map<String, Long> idByPathKey = new HashMap<>();
        for (KnowledgePoint node : ordered) {
            String parentKey = node.getParentId() == null ? ROOT_KEY : keyById.getOrDefault(node.getParentId(), ROOT_KEY);
            String norm = KnowledgePointTreeRules.normalizeNameKey(node.getName());
            String pathKey = pathKey(parentKey, norm);
            keyById.put(node.getId(), pathKey);
            idByPathKey.put(pathKey, node.getId());
        }
        return idByPathKey;
    }

    private static String childKey(String parentKey, String normalizedName) {
        return pathKey(parentKey, normalizedName);
    }
}
