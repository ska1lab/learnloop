package cn.learnloop.system.course.service.knowledge;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.CourseErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointImportPreviewVO;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointImportResultVO;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.invitation.CourseInvitationProperties;
import cn.learnloop.system.course.service.knowledge.KnowledgePointImportPlanner.ImportPlan;
import cn.learnloop.system.course.service.knowledge.KnowledgePointImportPlanner.PlannedChapter;
import cn.learnloop.system.course.service.knowledge.KnowledgePointImportPlanner.PlannedPoint;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * 课程知识点 XLSX 导入服务实现（Issue #76）。
 * <p>文件解析完全在写事务外进行，确认导入时在课程行锁内复核 {@code previewVersion}
 * （绑定操作者、课程、文件内容 SHA-256 与当前目录快照 {@code catalogVersion}），
 * 任何目录或文件变化均返回 {@code 200803} 且整批零写入；冲突整批零写入；成功写一条批次汇总审计。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class KnowledgePointImportServiceImpl implements IKnowledgePointImportService {

    private static final String IMPORT_PERMISSION = "course:knowledge:import";

    private final KnowledgePointMapper knowledgePointMapper;
    private final CourseAccessService courseAccessService;
    private final CourseInvitationProperties invitationProperties;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    @Value("${learnloop.course.knowledge-import.max-file-bytes:5242880}")
    private long maxFileBytes;

    @Value("${learnloop.course.knowledge-import.max-rows:500}")
    private int maxRows;

    @Value("${learnloop.course.knowledge-import.max-uncompressed-bytes:67108864}")
    private long maxUncompressedBytes;

    @Override
    public void assertCanDownloadTemplate(LoginUser actor,
                                          Long courseId,
                                          HttpRequestMeta meta,
                                          String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "DOWNLOAD_KNOWLEDGE_IMPORT_TEMPLATE");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
    }

    @Override
    public KnowledgePointImportPreviewVO previewImport(LoginUser actor,
                                                       Long courseId,
                                                       MultipartFile file,
                                                       HttpRequestMeta meta,
                                                       String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "PREVIEW_KNOWLEDGE_IMPORT");
        CourseAccessContext ctx = courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (CourseStatus.ARCHIVED.name().equals(ctx.course().getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }

        KnowledgePointImportWorkbook.ReadResult read = KnowledgePointImportWorkbook.readWithBytes(
                file, maxFileBytes, maxRows, maxUncompressedBytes);
        String fileHash = KnowledgePointImportPlanner.computeFileHash(read.fileBytes());

        List<KnowledgePoint> activeNodes;
        try {
            activeNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
        } catch (DataAccessException ex) {
            log.error("[knowledge-import][db error loading catalog for preview courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }

        String catalogVersion = KnowledgePointImportPlanner.computeCatalogVersion(ctx.course(), activeNodes);
        String previewVersion = KnowledgePointImportPlanner.computePreviewVersion(
                requirePreviewSecret(), actor.getUserId(), courseId, fileHash, catalogVersion);
        ImportPlan plan = KnowledgePointImportPlanner.plan(ctx.course(), activeNodes, read.rows());

        KnowledgePointImportPreviewVO vo = new KnowledgePointImportPreviewVO();
        vo.setCourseId(String.valueOf(courseId));
        vo.setTotalRows(plan.totalRows());
        vo.setNewChapterCount(plan.newChapterCount());
        vo.setNewPointCount(plan.newPointCount());
        vo.setSkipCount(plan.skipCount());
        vo.setErrorCount(plan.errorCount());
        vo.setCanCommit(plan.canCommit());
        vo.setPreviewVersion(previewVersion);
        vo.setCatalogVersion(catalogVersion);
        vo.setErrors(plan.errors());
        vo.setSkippedRows(plan.skippedRows());
        vo.setPreviewTree(plan.previewTree());
        return vo;
    }

    @Override
    public KnowledgePointImportResultVO confirmImport(LoginUser actor,
                                                      Long courseId,
                                                      MultipartFile file,
                                                      String previewVersion,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "CONFIRM_KNOWLEDGE_IMPORT");
        CourseAccessContext preCtx = courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (CourseStatus.ARCHIVED.name().equals(preCtx.course().getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }
        String submittedPreviewVersion = previewVersion == null ? "" : previewVersion.strip();
        if (submittedPreviewVersion.isEmpty() || submittedPreviewVersion.length() > 128) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_IMPORT_PREVIEW_CHANGED, "缺少有效的预览版本，请重新预览");
        }

        // 文件解析与校验在写事务外完成，避免长占数据库连接与行锁
        KnowledgePointImportWorkbook.ReadResult read = KnowledgePointImportWorkbook.readWithBytes(
                file, maxFileBytes, maxRows, maxUncompressedBytes);
        String fileHash = KnowledgePointImportPlanner.computeFileHash(read.fileBytes());
        String previewSecret = requirePreviewSecret();

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> confirmInTx(
                    actor, courseId, read.rows(), fileHash, submittedPreviewVersion, previewSecret, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
    }

    private KnowledgePointImportResultVO confirmInTx(LoginUser actor,
                                                     Long courseId,
                                                     List<KnowledgePointImportWorkbook.ParsedRow> rows,
                                                     String fileHash,
                                                     String submittedPreviewVersion,
                                                     String previewSecret,
                                                     HttpRequestMeta meta,
                                                     String requestPath) {
        CourseAccessRequirement requirement = new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, null, "CONFIRM_KNOWLEDGE_IMPORT");
        CourseAccessContext ctx = courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, IMPORT_PERMISSION, meta, requestPath);
        Course course = ctx.course();
        if (CourseStatus.ARCHIVED.name().equals(course.getStatus())) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_STATUS_NOT_ALLOWED);
        }

        List<KnowledgePoint> activeNodes = knowledgePointMapper.selectActiveByCourseId(courseId);
        String currentCatalogVersion = KnowledgePointImportPlanner.computeCatalogVersion(course, activeNodes);
        String expectedPreviewVersion = KnowledgePointImportPlanner.computePreviewVersion(
                previewSecret, actor.getUserId(), courseId, fileHash, currentCatalogVersion);
        if (!KnowledgePointImportPlanner.matchesPreviewVersion(expectedPreviewVersion, submittedPreviewVersion)) {
            throw new ServiceException(CourseErrorCodeConstants.COURSE_IMPORT_PREVIEW_CHANGED);
        }

        ImportPlan plan = KnowledgePointImportPlanner.plan(course, activeNodes, rows);
        if (!plan.canCommit()) {
            throw new ServiceException(
                    CourseErrorCodeConstants.KNOWLEDGE_POINT_STRUCTURE_CONFLICT,
                    "导入文件存在格式或层级冲突（" + plan.errorCount() + " 处），整批未写入，请修正后重新预览"
            );
        }

        LocalDateTime nowUtc = LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
        String actorKey = String.valueOf(actor.getUserId());
        String operationId = UUID.randomUUID().toString();

        // Build lookup map of existing path keys -> DB IDs and per-parent next sortOrder
        Map<String, Long> nodeIdByKey = buildExistingPathKeyToIdMap(activeNodes);
        Map<Long, Integer> nextSortOrderByParent = buildNextSortOrderByParent(activeNodes);

        // Insert missing chapters (level-1 before level-2)
        List<PlannedChapter> sortedChapters = new ArrayList<>(plan.newChapters());
        sortedChapters.sort(Comparator.comparingInt(PlannedChapter::depth));

        try {
            for (PlannedChapter ch : sortedChapters) {
                Long parentId = KnowledgePointImportPlanner.rootKey().equals(ch.parentKey())
                        ? null
                        : nodeIdByKey.get(ch.parentKey());
                int sortOrder = nextSortOrder(nextSortOrderByParent, parentId);
                KnowledgePoint entity = new KnowledgePoint();
                entity.setCourseId(courseId);
                entity.setParentId(parentId);
                entity.setNodeType(KnowledgeNodeType.CHAPTER.name());
                entity.setName(ch.name());
                entity.setIsKeyPoint(false);
                entity.setSortOrder(sortOrder);
                entity.setStatus(KnowledgePointStatus.ACTIVE.name());
                entity.setVersion(1);
                entity.setCreator(actorKey);
                entity.setCreateTime(nowUtc);
                entity.setUpdater(actorKey);
                entity.setUpdateTime(nowUtc);
                knowledgePointMapper.insertKnowledgePoint(entity);
                nodeIdByKey.put(ch.key(), entity.getId());
            }

            // Insert new knowledge points in Excel order
            for (PlannedPoint pt : plan.newPoints()) {
                Long parentId = KnowledgePointImportPlanner.rootKey().equals(pt.parentKey())
                        ? null
                        : nodeIdByKey.get(pt.parentKey());
                int sortOrder = nextSortOrder(nextSortOrderByParent, parentId);
                KnowledgePoint entity = new KnowledgePoint();
                entity.setCourseId(courseId);
                entity.setParentId(parentId);
                entity.setNodeType(KnowledgeNodeType.POINT.name());
                entity.setName(pt.name());
                entity.setDifficulty(pt.difficulty());
                entity.setEstimatedMinutes(pt.estimatedMinutes());
                entity.setIsKeyPoint(pt.isKeyPoint());
                entity.setSortOrder(sortOrder);
                entity.setStatus(KnowledgePointStatus.ACTIVE.name());
                entity.setVersion(1);
                entity.setCreator(actorKey);
                entity.setCreateTime(nowUtc);
                entity.setUpdater(actorKey);
                entity.setUpdateTime(nowUtc);
                knowledgePointMapper.insertKnowledgePoint(entity);
            }
        } catch (DuplicateKeyException ex) {
            throw new ServiceException(CourseErrorCodeConstants.KNOWLEDGE_POINT_DUPLICATE_NAME,
                    "导入过程中检测到同层级重名冲突，整批未写入，请重新预览");
        }

        // Batch summary audit log (NO file contents, NO node names)
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(courseId));
        detail.put("courseNo", course.getCourseNo());
        detail.put("operationId", operationId);
        detail.put("total", plan.totalRows());
        detail.put("createdChapterCount", plan.newChapterCount());
        detail.put("createdPointCount", plan.newPointCount());
        detail.put("skippedCount", plan.skipCount());
        detail.put("failedCount", 0);
        auditLogService.recordInCurrentTx(
                AuditEventType.COURSE_KNOWLEDGE_IMPORTED,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );

        return new KnowledgePointImportResultVO(
                operationId,
                plan.totalRows(),
                plan.newChapterCount(),
                plan.newPointCount(),
                plan.skipCount(),
                0
        );
    }

    private String requirePreviewSecret() {
        String secret = invitationProperties != null ? invitationProperties.getVerifierSecret() : null;
        if (secret == null || secret.isBlank()) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "导入预览校验密钥未配置");
        }
        return secret.strip();
    }

    private static Map<String, Long> buildExistingPathKeyToIdMap(List<KnowledgePoint> activeNodes) {
        Map<Long, KnowledgePoint> byId = new LinkedHashMap<>();
        for (KnowledgePoint node : activeNodes) {
            if (node != null && node.getId() != null && !Boolean.TRUE.equals(node.getDeleted())) {
                byId.put(node.getId(), node);
            }
        }
        List<KnowledgePoint> ordered = new ArrayList<>(byId.values());
        ordered.sort(Comparator.comparingInt(n -> KnowledgePointTreeRules.computeDepth(n.getId(), byId)));

        Map<Long, String> keyById = new HashMap<>();
        Map<String, Long> idByPathKey = new HashMap<>();
        String root = KnowledgePointImportPlanner.rootKey();
        for (KnowledgePoint node : ordered) {
            String parentKey = node.getParentId() == null ? root : keyById.getOrDefault(node.getParentId(), root);
            String norm = KnowledgePointTreeRules.normalizeNameKey(node.getName());
            String pathKey = parentKey + "/" + norm.length() + ":" + norm;
            keyById.put(node.getId(), pathKey);
            idByPathKey.put(pathKey, node.getId());
        }
        return idByPathKey;
    }

    private static Map<Long, Integer> buildNextSortOrderByParent(List<KnowledgePoint> activeNodes) {
        Map<Long, Integer> map = new HashMap<>();
        for (KnowledgePoint node : activeNodes) {
            if (node == null || Boolean.TRUE.equals(node.getDeleted())) {
                continue;
            }
            Long parentKey = node.getParentId();
            int next = (node.getSortOrder() == null ? 0 : node.getSortOrder()) + 1;
            map.merge(parentKey, next, Math::max);
        }
        return map;
    }

    private static int nextSortOrder(Map<Long, Integer> nextSortOrderByParent, Long parentId) {
        int order = nextSortOrderByParent.getOrDefault(parentId, 0);
        nextSortOrderByParent.put(parentId, order + 1);
        return order;
    }
}
