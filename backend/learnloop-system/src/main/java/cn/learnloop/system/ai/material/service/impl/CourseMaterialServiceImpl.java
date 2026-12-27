package cn.learnloop.system.ai.material.service.impl;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.material.domain.bo.MaterialPageFilter;
import cn.learnloop.system.ai.material.domain.bo.MaterialPageQueryBO;
import cn.learnloop.system.ai.material.domain.bo.MaterialUpdateBO;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialAccessLog;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialFile;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialIdempotency;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialQuota;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.entity.RagIndexJob;
import cn.learnloop.system.ai.material.domain.enums.MaterialCategory;
import cn.learnloop.system.ai.material.domain.enums.MaterialFileFormat;
import cn.learnloop.system.ai.material.domain.enums.MaterialHiddenContentStatus;
import cn.learnloop.system.ai.material.domain.enums.MaterialIndexStatus;
import cn.learnloop.system.ai.material.domain.enums.MaterialOperation;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.domain.enums.MaterialVisibility;
import cn.learnloop.system.ai.material.domain.enums.RagIndexJobKind;
import cn.learnloop.system.ai.material.domain.enums.RagIndexJobStatus;
import cn.learnloop.system.ai.material.domain.vo.MaterialDetailVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialKnowledgePointRow;
import cn.learnloop.system.ai.material.domain.vo.MaterialKnowledgePointVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialListItemVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialListRow;
import cn.learnloop.system.ai.material.domain.vo.MaterialQuotaVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialUploadResultVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialVersionSummaryVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialVersionVO;
import cn.learnloop.system.ai.material.mapper.CourseMaterialAccessLogMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialFileMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialIdempotencyMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialKnowledgePointMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialQuotaMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.mapper.RagIndexJobMapper;
import cn.learnloop.system.ai.material.service.ICourseMaterialService;
import cn.learnloop.system.ai.material.service.MaterialDownload;
import cn.learnloop.system.ai.material.service.MaterialRules;
import cn.learnloop.system.ai.material.service.MaterialVersionGuard;
import cn.learnloop.system.ai.material.storage.MaterialFileStorage;
import cn.learnloop.system.ai.material.storage.MaterialProperties;
import cn.learnloop.system.ai.material.storage.StagedMaterialFile;
import cn.learnloop.system.ai.material.storage.StoredMaterialFile;
import cn.learnloop.system.ai.material.validation.MaterialFileValidator;
import cn.learnloop.system.ai.material.validation.PptxHiddenContentInspector;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.domain.enums.KnowledgeNodeType;
import cn.learnloop.system.course.domain.enums.KnowledgePointStatus;
import cn.learnloop.system.course.mapper.KnowledgePointMapper;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessDeniedInTxException;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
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
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Web 教师端课程资料管理、私有原件与授权查阅实现（M3-E03）。
 * <p>所有写操作先无锁直查课程权限（幂等重放前重新授权），再在短事务内按
 * {@code sys_user -> course -> course_member -> sys_session -> course_material -> quota} 顺序加锁复核；
 * 大文件仅在校验通过后于事务外暂存，事务内提交到最终对象目录并在失败时补偿删除自有存储键。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class CourseMaterialServiceImpl implements ICourseMaterialService {

    private static final EnumSet<CourseStatus> WRITABLE_COURSE_STATUSES =
            EnumSet.of(CourseStatus.PREPARING, CourseStatus.ONGOING);
    private static final String RESOURCE_TYPE = "MATERIAL";

    private final CourseAccessService courseAccessService;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialFileMapper fileMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final CourseMaterialKnowledgePointMapper knowledgePointLinkMapper;
    private final CourseMaterialQuotaMapper quotaMapper;
    private final CourseMaterialIdempotencyMapper idempotencyMapper;
    private final CourseMaterialAccessLogMapper accessLogMapper;
    private final RagIndexJobMapper ragIndexJobMapper;
    private final KnowledgePointMapper knowledgePointMapper;
    private final MaterialFileValidator fileValidator;
    private final PptxHiddenContentInspector hiddenContentInspector;
    private final MaterialFileStorage fileStorage;
    private final MaterialProperties materialProperties;
    private final AuditLogService auditLogService;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    private record PreparedUpload(String originalFileName,
                                  MaterialFileFormat format,
                                  StagedMaterialFile staged,
                                  MaterialHiddenContentStatus hiddenContentStatus) {
    }

    private record NormalizedCreate(String name,
                                    String description,
                                    MaterialCategory category,
                                    List<Long> knowledgePointIds) {
    }

    private record NormalizedUpdate(boolean namePresent,
                                    String name,
                                    boolean descriptionPresent,
                                    String description,
                                    boolean categoryPresent,
                                    MaterialCategory category,
                                    boolean visibilityPresent,
                                    MaterialVisibility visibility,
                                    boolean knowledgePointIdsPresent,
                                    List<Long> knowledgePointIds) {
    }

    // =====================================================================================
    // 查询
    // =====================================================================================

    @Override
    public PageResult<MaterialListItemVO> pageMaterials(LoginUser actor,
                                                        Long courseId,
                                                        MaterialPageQueryBO query,
                                                        HttpRequestMeta meta,
                                                        String requestPath) {
        courseAccessService.requireAccess(
                actor,
                courseId,
                teacherReadRequirement("LIST_MATERIALS"),
                meta,
                requestPath
        );
        MaterialPageQueryBO safeQuery = query != null ? query : new MaterialPageQueryBO();
        int pageNo = safeQuery.getPageNo() == null ? 1 : safeQuery.getPageNo();
        int pageSize = safeQuery.getPageSize() == null ? 10 : safeQuery.getPageSize();
        if (pageNo < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "页码最小值为 1");
        }
        if (pageSize < 1 || pageSize > 100) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "每页条数必须在 1 到 100 之间");
        }

        MaterialPageFilter filter = new MaterialPageFilter();
        filter.setCourseId(courseId);
        String rawView = safeQuery.getView();
        String view = rawView == null || rawView.isBlank() ? "all" : rawView.strip().toLowerCase(Locale.ROOT);
        switch (view) {
            case "all" -> filter.setScope("ALL");
            case "processing" -> filter.setScope("PROCESSING");
            case "failed" -> filter.setScope("FAILED");
            case "trash" -> filter.setScope("TRASH");
            default -> throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "view 参数不正确");
        }
        String keyword = MaterialRules.trimToNull(safeQuery.getKeyword());
        if (keyword != null) {
            if (keyword.length() > 100) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "搜索关键词不能超过 100 个字符");
            }
            filter.setKeywordPattern(CourseRules.escapeLikePattern(keyword));
        }
        MaterialCategory category = parseOptionalCategory(safeQuery.getCategory());
        if (category != null) {
            filter.setCategory(category.name());
        }
        if (safeQuery.getKnowledgePointId() != null) {
            if (safeQuery.getKnowledgePointId() <= 0) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "knowledgePointId 参数不正确");
            }
            filter.setKnowledgePointId(safeQuery.getKnowledgePointId());
        }
        MaterialVisibility visibility = parseOptionalVisibility(safeQuery.getVisibility());
        if (visibility != null) {
            filter.setVisibility(visibility.name());
        }
        MaterialIndexStatus indexStatus = parseOptionalIndexStatus(safeQuery.getIndexStatus());
        if (indexStatus != null) {
            filter.setIndexStatus(indexStatus.name());
        }

        try {
            long total = materialMapper.countMaterials(filter);
            if (total <= 0) {
                return new PageResult<>(List.of(), 0L);
            }
            long offset = (long) (pageNo - 1) * pageSize;
            List<MaterialListRow> rows = materialMapper.selectMaterialPage(filter, offset, pageSize);
            List<MaterialListItemVO> list = new ArrayList<>(rows.size());
            for (MaterialListRow row : rows) {
                list.add(toListItem(row));
            }
            return new PageResult<>(list, total);
        } catch (DataAccessException ex) {
            log.error("[material][db error listing materials courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public MaterialQuotaVO getQuota(LoginUser actor,
                                    Long courseId,
                                    HttpRequestMeta meta,
                                    String requestPath) {
        courseAccessService.requireAccess(
                actor,
                courseId,
                teacherReadRequirement("QUERY_MATERIAL_QUOTA"),
                meta,
                requestPath
        );
        try {
            CourseMaterialQuota quota = quotaMapper.selectByCourseId(courseId);
            long limit = quota != null && quota.getQuotaBytes() != null
                    ? quota.getQuotaBytes()
                    : materialProperties.getDefaultQuotaBytes();
            long used = quota != null && quota.getUsedBytes() != null ? quota.getUsedBytes() : 0L;
            long remaining = Math.max(0L, limit - used);
            boolean nearLimit = limit > 0 && used >= limit - limit / 5;
            return new MaterialQuotaVO(limit, used, remaining, nearLimit);
        } catch (DataAccessException ex) {
            log.error("[material][db error reading quota courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public MaterialDetailVO getMaterialDetail(LoginUser actor,
                                              Long courseId,
                                              Long materialId,
                                              HttpRequestMeta meta,
                                              String requestPath) {
        courseAccessService.requireAccess(
                actor,
                courseId,
                teacherReadRequirement("QUERY_MATERIAL"),
                meta,
                requestPath
        );
        try {
            CourseMaterial material = materialMapper.selectByIdAny(materialId);
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    material != null ? material.getCourseId() : null,
                    actor,
                    RESOURCE_TYPE,
                    "QUERY_MATERIAL",
                    meta,
                    requestPath
            );
            return buildDetail(material);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[material][db error querying detail courseId={} materialId={} err={}]",
                    courseId, materialId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    // =====================================================================================
    // 上传 / 替换
    // =====================================================================================

    @Override
    public MaterialUploadResultVO uploadMaterial(LoginUser actor,
                                                 Long courseId,
                                                 String name,
                                                 String description,
                                                 String category,
                                                 List<Long> knowledgePointIds,
                                                 MultipartFile file,
                                                 String idempotencyKey,
                                                 HttpRequestMeta meta,
                                                 String requestPath) {
        CourseAccessRequirement requirement = teacherWriteRequirement("UPLOAD_MATERIAL");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        validateIdempotencyKey(idempotencyKey);
        NormalizedCreate normalized = normalizeCreate(name, description, category, knowledgePointIds);
        PreparedUpload prepared = prepareUpload(file);
        String requestHash = MaterialRules.computeUploadRequestHash(
                prepared.staged().sha256(),
                prepared.originalFileName(),
                normalized.name(),
                normalized.description(),
                normalized.category().name(),
                normalized.knowledgePointIds()
        );

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        StoredMaterialFile[] committed = new StoredMaterialFile[1];
        try {
            return tx.execute(status -> uploadInTx(
                    actor, courseId, normalized, prepared, idempotencyKey, requestHash,
                    requirement, meta, requestPath, committed));
        } catch (CourseAccessDeniedInTxException ex) {
            cleanupCommitted(committed[0]);
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            cleanupCommitted(committed[0]);
            return resolveDuplicateResult(
                    ex, actor, courseId, MaterialOperation.UPLOAD, "", idempotencyKey, requestHash);
        } catch (ServiceException ex) {
            cleanupCommitted(committed[0]);
            throw ex;
        } catch (DataAccessException ex) {
            cleanupCommitted(committed[0]);
            log.error("[material][db error uploading courseId={} err={}]", courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        } finally {
            fileStorage.deleteStaged(prepared.staged());
        }
    }

    @Override
    public MaterialUploadResultVO replaceMaterial(LoginUser actor,
                                                  Long courseId,
                                                  Long materialId,
                                                  Integer expectedVersion,
                                                  MultipartFile file,
                                                  String idempotencyKey,
                                                  HttpRequestMeta meta,
                                                  String requestPath) {
        CourseAccessRequirement requirement = teacherWriteRequirement("REPLACE_MATERIAL");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        validateIdempotencyKey(idempotencyKey);
        if (materialId == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "materialId 不能为空");
        }
        if (expectedVersion == null || expectedVersion < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "expectedVersion 必须为正整数");
        }
        PreparedUpload prepared = prepareUpload(file);
        String requestHash = MaterialRules.computeReplaceRequestHash(
                prepared.staged().sha256(),
                prepared.originalFileName(),
                materialId,
                expectedVersion
        );
        String targetScope = String.valueOf(materialId);

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        StoredMaterialFile[] committed = new StoredMaterialFile[1];
        try {
            return tx.execute(status -> replaceInTx(
                    actor, courseId, materialId, expectedVersion, prepared, idempotencyKey,
                    targetScope, requestHash, requirement, meta, requestPath, committed));
        } catch (CourseAccessDeniedInTxException ex) {
            cleanupCommitted(committed[0]);
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            cleanupCommitted(committed[0]);
            return resolveDuplicateResult(
                    ex, actor, courseId, MaterialOperation.REPLACE, targetScope, idempotencyKey, requestHash);
        } catch (ServiceException ex) {
            cleanupCommitted(committed[0]);
            throw ex;
        } catch (DataAccessException ex) {
            cleanupCommitted(committed[0]);
            log.error("[material][db error replacing courseId={} materialId={} err={}]",
                    courseId, materialId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        } finally {
            fileStorage.deleteStaged(prepared.staged());
        }
    }

    private MaterialUploadResultVO uploadInTx(LoginUser actor,
                                              Long courseId,
                                              NormalizedCreate normalized,
                                              PreparedUpload prepared,
                                              String idempotencyKey,
                                              String requestHash,
                                              CourseAccessRequirement requirement,
                                              HttpRequestMeta meta,
                                              String requestPath,
                                              StoredMaterialFile[] committed) {
        courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:material:upload", meta, requestPath);
        Long actorId = actor.getUserId();
        String actorKey = String.valueOf(actorId);
        LocalDateTime now = nowUtc();

        CourseMaterialIdempotency existing = idempotencyMapper.selectByKey(
                actorId, courseId, MaterialOperation.UPLOAD.name(), "", idempotencyKey);
        if (existing != null) {
            if (isActiveIdempotency(existing, now)) {
                if (Objects.equals(existing.getRequestHash(), requestHash)) {
                    return new MaterialUploadResultVO(
                            String.valueOf(existing.getMaterialId()),
                            String.valueOf(existing.getVersionId()));
                }
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_IDEMPOTENCY_CONFLICT);
            }
            idempotencyMapper.deleteById(existing.getId());
        }

        CourseMaterialQuota quota = lockQuotaOrCreate(courseId, actorKey, now);
        checkQuota(quota, prepared.staged().sizeBytes());
        CourseMaterialFile duplicate = fileMapper.selectActiveByCourseAndSha(
                courseId, prepared.staged().sha256());
        if (duplicate != null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_DUPLICATE_FILE);
        }
        if (!normalized.knowledgePointIds().isEmpty()) {
            validateNewKnowledgePoints(courseId, normalized.knowledgePointIds());
        }

        StoredMaterialFile stored = fileStorage.commit(prepared.staged());
        committed[0] = stored;

        CourseMaterialFile file = new CourseMaterialFile();
        file.setCourseId(courseId);
        file.setStorageKey(stored.storageKey());
        file.setFileFormat(prepared.format().name());
        file.setSizeBytes(prepared.staged().sizeBytes());
        file.setSha256(prepared.staged().sha256());
        file.setCreator(actorKey);
        file.setCreateTime(now);
        file.setUpdater(actorKey);
        file.setUpdateTime(now);
        fileMapper.insertFile(file);

        CourseMaterial material = new CourseMaterial();
        material.setCourseId(courseId);
        material.setName(normalized.name());
        material.setDescription(normalized.description());
        material.setCategory(normalized.category().name());
        material.setVisibility(MaterialVisibility.TEACHER_ONLY.name());
        material.setCurrentVersionId(null);
        material.setDeleted(false);
        material.setVersion(1);
        material.setCreator(actorKey);
        material.setCreateTime(now);
        material.setUpdater(actorKey);
        material.setUpdateTime(now);
        materialMapper.insertMaterial(material);

        CourseMaterialVersion version = new CourseMaterialVersion();
        version.setCourseId(courseId);
        version.setMaterialId(material.getId());
        version.setFileId(file.getId());
        version.setVersionNo(1);
        version.setOriginalFileName(prepared.originalFileName());
        version.setState(MaterialVersionState.CURRENT.name());
        version.setIndexStatus(MaterialIndexStatus.PENDING.name());
        version.setHiddenContentStatus(prepared.hiddenContentStatus().name());
        version.setCreator(actorKey);
        version.setCreateTime(now);
        version.setUpdater(actorKey);
        version.setUpdateTime(now);
        versionMapper.insertVersion(version);

        if (materialMapper.bindInitialCurrentVersion(
                material.getId(), material.getVersion(), version.getId(), actorKey, now) != 1) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        }
        if (!normalized.knowledgePointIds().isEmpty()) {
            knowledgePointLinkMapper.insertBatch(courseId, material.getId(), normalized.knowledgePointIds());
        }
        insertJob(courseId, material.getId(), version.getId(), RagIndexJobKind.INITIAL_INDEX, actorKey, now);
        if (quotaMapper.addUsed(courseId, prepared.staged().sizeBytes(), actorKey, now) != 1) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_QUOTA_EXCEEDED);
        }

        CourseMaterialIdempotency record = new CourseMaterialIdempotency();
        record.setActorUserId(actorId);
        record.setCourseId(courseId);
        record.setOperation(MaterialOperation.UPLOAD.name());
        record.setTargetScope("");
        record.setIdempotencyKey(idempotencyKey);
        record.setRequestHash(requestHash);
        record.setMaterialId(material.getId());
        record.setVersionId(version.getId());
        record.setExpiresAt(now.plus(materialProperties.getIdempotencyRetention()));
        record.setCreatedAt(now);
        idempotencyMapper.insertIdempotency(record);

        recordAuditInTx(AuditEventType.MATERIAL_UPLOADED, actor, meta, courseId,
                "UPLOAD_MATERIAL", null, materialScope(material.getId(), version.getId()));

        return new MaterialUploadResultVO(
                String.valueOf(material.getId()), String.valueOf(version.getId()));
    }

    private MaterialUploadResultVO replaceInTx(LoginUser actor,
                                               Long courseId,
                                               Long materialId,
                                               Integer expectedVersion,
                                               PreparedUpload prepared,
                                               String idempotencyKey,
                                               String targetScope,
                                               String requestHash,
                                               CourseAccessRequirement requirement,
                                               HttpRequestMeta meta,
                                               String requestPath,
                                               StoredMaterialFile[] committed) {
        courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:material:replace", meta, requestPath);
        Long actorId = actor.getUserId();
        String actorKey = String.valueOf(actorId);
        LocalDateTime now = nowUtc();

        CourseMaterial material = materialMapper.selectByIdAny(materialId);
        if (material == null || !courseId.equals(material.getCourseId())) {
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    material != null ? material.getCourseId() : null,
                    actor,
                    RESOURCE_TYPE,
                    "REPLACE_MATERIAL",
                    meta,
                    requestPath
            );
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_FOUND);
        }
        material = materialMapper.selectByIdForUpdate(materialId);
        if (material == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_FOUND);
        }

        CourseMaterialIdempotency existing = idempotencyMapper.selectByKey(
                actorId, courseId, MaterialOperation.REPLACE.name(), targetScope, idempotencyKey);
        if (existing != null) {
            if (isActiveIdempotency(existing, now)) {
                if (Objects.equals(existing.getRequestHash(), requestHash)) {
                    return new MaterialUploadResultVO(
                            String.valueOf(existing.getMaterialId()),
                            String.valueOf(existing.getVersionId()));
                }
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_IDEMPOTENCY_CONFLICT);
            }
            idempotencyMapper.deleteById(existing.getId());
        }

        if (Boolean.TRUE.equals(material.getDeleted())) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
        }
        if (material.getPurgedAt() != null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_PURGED);
        }
        if (!Objects.equals(material.getVersion(), expectedVersion)) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        }
        if (versionMapper.selectCandidateByMaterial(materialId) != null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_CANDIDATE_EXISTS);
        }

        CourseMaterialQuota quota = lockQuotaOrCreate(courseId, actorKey, now);
        checkQuota(quota, prepared.staged().sizeBytes());
        if (fileMapper.selectActiveByCourseAndSha(courseId, prepared.staged().sha256()) != null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_DUPLICATE_FILE);
        }

        StoredMaterialFile stored = fileStorage.commit(prepared.staged());
        committed[0] = stored;

        CourseMaterialFile file = new CourseMaterialFile();
        file.setCourseId(courseId);
        file.setStorageKey(stored.storageKey());
        file.setFileFormat(prepared.format().name());
        file.setSizeBytes(prepared.staged().sizeBytes());
        file.setSha256(prepared.staged().sha256());
        file.setCreator(actorKey);
        file.setCreateTime(now);
        file.setUpdater(actorKey);
        file.setUpdateTime(now);
        fileMapper.insertFile(file);

        int nextVersionNo = versionMapper.maxVersionNo(materialId) + 1;
        CourseMaterialVersion version = new CourseMaterialVersion();
        version.setCourseId(courseId);
        version.setMaterialId(materialId);
        version.setFileId(file.getId());
        version.setVersionNo(nextVersionNo);
        version.setOriginalFileName(prepared.originalFileName());
        version.setState(MaterialVersionState.CANDIDATE.name());
        version.setIndexStatus(MaterialIndexStatus.PENDING.name());
        version.setHiddenContentStatus(prepared.hiddenContentStatus().name());
        version.setCreator(actorKey);
        version.setCreateTime(now);
        version.setUpdater(actorKey);
        version.setUpdateTime(now);
        versionMapper.insertVersion(version);

        insertJob(courseId, materialId, version.getId(), RagIndexJobKind.REPLACE_INDEX, actorKey, now);
        if (quotaMapper.addUsed(courseId, prepared.staged().sizeBytes(), actorKey, now) != 1) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_QUOTA_EXCEEDED);
        }

        CourseMaterialIdempotency record = new CourseMaterialIdempotency();
        record.setActorUserId(actorId);
        record.setCourseId(courseId);
        record.setOperation(MaterialOperation.REPLACE.name());
        record.setTargetScope(targetScope);
        record.setIdempotencyKey(idempotencyKey);
        record.setRequestHash(requestHash);
        record.setMaterialId(materialId);
        record.setVersionId(version.getId());
        record.setExpiresAt(now.plus(materialProperties.getIdempotencyRetention()));
        record.setCreatedAt(now);
        idempotencyMapper.insertIdempotency(record);

        recordAuditInTx(AuditEventType.MATERIAL_VERSION_REPLACED, actor, meta, courseId,
                "REPLACE_MATERIAL", null, materialScope(materialId, version.getId()));

        return new MaterialUploadResultVO(String.valueOf(materialId), String.valueOf(version.getId()));
    }

    private MaterialUploadResultVO resolveDuplicateResult(DuplicateKeyException ex,
                                                          LoginUser actor,
                                                          Long courseId,
                                                          MaterialOperation operation,
                                                          String targetScope,
                                                          String idempotencyKey,
                                                          String requestHash) {
        String hint = duplicateKeyHint(ex);
        if (hint.contains("course_material_idempotency")) {
            CourseMaterialIdempotency existing;
            try {
                existing = idempotencyMapper.selectByKey(
                        actor.getUserId(), courseId, operation.name(), targetScope, idempotencyKey);
            } catch (DataAccessException dbEx) {
                throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
            }
            if (existing != null
                    && isActiveIdempotency(existing, nowUtc())
                    && Objects.equals(existing.getRequestHash(), requestHash)) {
                return new MaterialUploadResultVO(
                        String.valueOf(existing.getMaterialId()),
                        String.valueOf(existing.getVersionId()));
            }
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_IDEMPOTENCY_CONFLICT);
        }
        if (hint.contains("course_material_file_course_sha256")) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_DUPLICATE_FILE);
        }
        if (hint.contains("course_material_version_candidate")) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_CANDIDATE_EXISTS);
        }
        if (hint.contains("rag_index_job_active_version")) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        }
        throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
    }

    // =====================================================================================
    // 编辑 / 确认 / 删除 / 恢复
    // =====================================================================================

    @Override
    public MaterialDetailVO updateMaterial(LoginUser actor,
                                           Long courseId,
                                           Long materialId,
                                           MaterialUpdateBO bo,
                                           HttpRequestMeta meta,
                                           String requestPath) {
        CourseAccessRequirement requirement = teacherWriteRequirement("UPDATE_MATERIAL");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (bo == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求体不能为空");
        }
        if (bo.hasUnknownFields()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请求包含不支持的字段");
        }
        if (bo.getExpectedVersion() == null || bo.getExpectedVersion() < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "expectedVersion 必须为正整数");
        }
        if (!bo.hasAnyMutableField()) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请至少提交一个可修改字段");
        }
        NormalizedUpdate update = normalizeUpdate(bo);

        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> updateInTx(
                    actor, courseId, materialId, bo.getExpectedVersion(), update, requirement, meta, requestPath));
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[material][db error updating courseId={} materialId={} err={}]",
                    courseId, materialId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private MaterialDetailVO updateInTx(LoginUser actor,
                                        Long courseId,
                                        Long materialId,
                                        Integer expectedVersion,
                                        NormalizedUpdate update,
                                        CourseAccessRequirement requirement,
                                        HttpRequestMeta meta,
                                        String requestPath) {
        courseAccessService.lockAndRequireAccessInTx(
                actor, courseId, requirement, "course:material:update", meta, requestPath);
        CourseMaterial material = lockOwnedMaterialInTx(
                actor, courseId, materialId, "UPDATE_MATERIAL", meta, requestPath);
        if (Boolean.TRUE.equals(material.getDeleted())) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
        }
        if (material.getPurgedAt() != null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_PURGED);
        }
        if (!Objects.equals(material.getVersion(), expectedVersion)) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        }

        String actorKey = String.valueOf(actor.getUserId());
        LocalDateTime now = nowUtc();

        String newName = update.namePresent() ? update.name() : material.getName();
        String newDescription = update.descriptionPresent() ? update.description() : material.getDescription();
        String newCategory = update.categoryPresent() ? update.category().name() : material.getCategory();
        String newVisibility = update.visibilityPresent() ? update.visibility().name() : material.getVisibility();

        List<Long> currentKpIds = knowledgePointLinkMapper.selectKnowledgePointIds(courseId, materialId);
        List<Long> requestedKpIds = update.knowledgePointIdsPresent()
                ? update.knowledgePointIds()
                : currentKpIds;
        boolean kpChanged = update.knowledgePointIdsPresent() && !requestedKpIds.equals(currentKpIds);

        boolean nameChanged = !Objects.equals(newName, material.getName());
        boolean descriptionChanged = !Objects.equals(newDescription, material.getDescription());
        boolean categoryChanged = !Objects.equals(newCategory, material.getCategory());
        boolean visibilityChanged = !Objects.equals(newVisibility, material.getVisibility());
        boolean metadataChanged = nameChanged || descriptionChanged || categoryChanged;

        if (!metadataChanged && !kpChanged && !visibilityChanged) {
            return buildDetail(materialMapper.selectByIdAny(materialId));
        }
        if (kpChanged) {
            Set<Long> existing = new HashSet<>(currentKpIds);
            List<Long> additions = requestedKpIds.stream()
                    .filter(id -> !existing.contains(id))
                    .collect(Collectors.toList());
            if (!additions.isEmpty()) {
                validateNewKnowledgePoints(courseId, additions);
            }
        }
        boolean raisingVisibility = visibilityChanged
                && MaterialVisibility.ALL_COURSE.name().equals(newVisibility);
        if (raisingVisibility) {
            ensureCurrentVersionOpenableForAllCourse(material);
        }

        if (materialMapper.updateMetadata(
                materialId, expectedVersion, newName, newDescription, newCategory, newVisibility,
                actorKey, now) != 1) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        }
        if (kpChanged) {
            knowledgePointLinkMapper.deleteByMaterial(courseId, materialId);
            if (!requestedKpIds.isEmpty()) {
                knowledgePointLinkMapper.insertBatch(courseId, materialId, requestedKpIds);
            }
        }

        if (metadataChanged || kpChanged) {
            List<String> changedFields = new ArrayList<>();
            if (nameChanged) {
                changedFields.add("name");
            }
            if (descriptionChanged) {
                changedFields.add("description");
            }
            if (categoryChanged) {
                changedFields.add("category");
            }
            if (kpChanged) {
                changedFields.add("knowledgePointIds");
            }
            Map<String, Object> detail = baseAuditDetail(
                    courseId, "UPDATE_MATERIAL", materialScope(materialId, null));
            detail.put("updatedFields", String.join(",", changedFields));
            auditLogService.recordInCurrentTx(
                    AuditEventType.MATERIAL_UPDATED,
                    actor.getUserId(), null, actor.getSessionId(), actor.getClientType(),
                    clientIp(meta), true, null, detail);
        }
        if (visibilityChanged) {
            if (MaterialVisibility.TEACHER_ONLY.name().equals(newVisibility)) {
                Map<String, Object> detail = baseAuditDetail(
                        courseId, "REVOKE_MATERIAL_VISIBILITY", materialScope(materialId, null));
                detail.put("reason", "VISIBILITY_LOWERED");
                auditLogService.enqueueOutboxInCurrentTx(
                        AuditEventType.MATERIAL_VISIBILITY_REVOKED,
                        actor.getUserId(), null, actor.getSessionId(), actor.getClientType(),
                        clientIp(meta), true, "VISIBILITY_LOWERED", detail);
                auditLogService.scheduleOutboxFlushAfterCommit(10);
            } else {
                Map<String, Object> detail = baseAuditDetail(
                        courseId, "GRANT_MATERIAL_VISIBILITY", materialScope(materialId, null));
                auditLogService.recordInCurrentTx(
                        AuditEventType.MATERIAL_VISIBILITY_GRANTED,
                        actor.getUserId(), null, actor.getSessionId(), actor.getClientType(),
                        clientIp(meta), true, null, detail);
            }
        }
        return buildDetail(materialMapper.selectByIdAny(materialId));
    }

    @Override
    public MaterialDetailVO confirmHiddenContent(LoginUser actor,
                                                 Long courseId,
                                                 Long materialId,
                                                 Long versionId,
                                                 HttpRequestMeta meta,
                                                 String requestPath) {
        CourseAccessRequirement requirement = teacherWriteRequirement("CONFIRM_MATERIAL_HIDDEN_CONTENT");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (versionId == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "versionId 不能为空");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                courseAccessService.lockAndRequireAccessInTx(
                        actor, courseId, requirement, "course:material:update", meta, requestPath);
                CourseMaterial material = lockOwnedMaterialInTx(
                        actor, courseId, materialId, "CONFIRM_HIDDEN_CONTENT", meta, requestPath);
                if (Boolean.TRUE.equals(material.getDeleted())) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
                }
                if (material.getPurgedAt() != null) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_PURGED);
                }
                CourseMaterialVersion version = versionMapper.selectInMaterialForUpdate(
                        courseId, materialId, versionId);
                if (version == null) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_NOT_FOUND);
                }
                if (!MaterialHiddenContentStatus.HIDDEN_DETECTED.name().equals(version.getHiddenContentStatus())) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_HIDDEN_CONFIRM_NOT_ALLOWED);
                }
                if (version.getHiddenConfirmedBy() == null || version.getHiddenConfirmedAt() == null) {
                    String actorKey = String.valueOf(actor.getUserId());
                    LocalDateTime now = nowUtc();
                    if (versionMapper.updateHiddenConfirm(
                            versionId, actor.getUserId(), now, actorKey) != 1) {
                        throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
                    }
                    recordAuditInTx(
                            AuditEventType.MATERIAL_HIDDEN_CONTENT_CONFIRMED,
                            actor, meta, courseId, "CONFIRM_HIDDEN_CONTENT", null,
                            materialScope(materialId, versionId));
                }
                return buildDetail(materialMapper.selectByIdAny(materialId));
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[material][db error confirming hidden content courseId={} materialId={} err={}]",
                    courseId, materialId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public MaterialDetailVO deleteMaterial(LoginUser actor,
                                           Long courseId,
                                           Long materialId,
                                           Integer expectedVersion,
                                           HttpRequestMeta meta,
                                           String requestPath) {
        CourseAccessRequirement requirement = teacherWriteRequirement("DELETE_MATERIAL");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        if (expectedVersion == null || expectedVersion < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "expectedVersion 必须为正整数");
        }
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                courseAccessService.lockAndRequireAccessInTx(
                        actor, courseId, requirement, "course:material:delete", meta, requestPath);
                CourseMaterial material = lockOwnedMaterialInTx(
                        actor, courseId, materialId, "DELETE_MATERIAL", meta, requestPath);
                if (material.getPurgedAt() != null) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_PURGED);
                }
                if (Boolean.TRUE.equals(material.getDeleted())) {
                    return buildDetail(material);
                }
                if (!Objects.equals(material.getVersion(), expectedVersion)) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
                }
                Long actorId = actor.getUserId();
                String actorKey = String.valueOf(actorId);
                LocalDateTime now = nowUtc();
                if (materialMapper.softDelete(
                        materialId, expectedVersion, actorId, now, actorKey) != 1) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
                }
                ragIndexJobMapper.cancelActiveByMaterial(materialId, "MATERIAL_DELETED", actorKey, now);
                versionMapper.invalidateCandidatesByMaterial(materialId, actorKey, now);

                Map<String, Object> detail = baseAuditDetail(
                        courseId, "DELETE_MATERIAL", materialScope(materialId, material.getCurrentVersionId()));
                detail.put("reason", "MATERIAL_DELETED");
                auditLogService.enqueueOutboxInCurrentTx(
                        AuditEventType.MATERIAL_DELETED,
                        actorId, null, actor.getSessionId(), actor.getClientType(),
                        clientIp(meta), true, "MATERIAL_DELETED", detail);
                auditLogService.scheduleOutboxFlushAfterCommit(10);
                return buildDetail(materialMapper.selectByIdAny(materialId));
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[material][db error deleting courseId={} materialId={} err={}]",
                    courseId, materialId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public MaterialDetailVO restoreMaterial(LoginUser actor,
                                            Long courseId,
                                            Long materialId,
                                            HttpRequestMeta meta,
                                            String requestPath) {
        CourseAccessRequirement requirement = teacherWriteRequirement("RESTORE_MATERIAL");
        courseAccessService.requireAccess(actor, courseId, requirement, meta, requestPath);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        try {
            return tx.execute(status -> {
                courseAccessService.lockAndRequireAccessInTx(
                        actor, courseId, requirement, "course:material:restore", meta, requestPath);
                CourseMaterial material = lockOwnedMaterialInTx(
                        actor, courseId, materialId, "RESTORE_MATERIAL", meta, requestPath);
                if (material.getPurgedAt() != null) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_PURGED);
                }
                if (!Boolean.TRUE.equals(material.getDeleted())) {
                    return buildDetail(material);
                }
                LocalDateTime now = nowUtc();
                LocalDateTime deletedAt = material.getDeletedAt();
                if (deletedAt == null) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
                }
                LocalDateTime deadline = deletedAt.plus(materialProperties.getTrashRetention());
                if (now.isAfter(deadline)) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_RESTORE_EXPIRED);
                }
                if (material.getCurrentVersionId() == null) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
                }
                CourseMaterialVersion currentVersion = versionMapper.selectInMaterialForUpdate(
                        courseId, materialId, material.getCurrentVersionId());
                if (currentVersion == null) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
                }
                CourseMaterialFile currentFile = currentVersion.getFileId() == null
                        ? null
                        : fileMapper.selectById(currentVersion.getFileId());
                if (currentFile == null
                        || currentFile.getPurgedAt() != null
                        || currentFile.getPurgeRequestedAt() != null
                        || !fileStorage.exists(currentFile.getStorageKey())) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
                }
                // 恢复时重新检测隐藏内容，旧确认不得沿用；检测不可靠时保持仅教师可见。
                MaterialHiddenContentStatus hiddenStatus = MaterialHiddenContentStatus.CLEAR;
                if (MaterialFileFormat.PPTX.name().equals(currentFile.getFileFormat())) {
                    Path originalPath = fileStorage.findExistingObject(currentFile.getStorageKey());
                    if (originalPath == null) {
                        throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
                    }
                    hiddenStatus = hiddenContentInspector.inspect(originalPath).status();
                }
                Long actorId = actor.getUserId();
                String actorKey = String.valueOf(actorId);
                if (materialMapper.restore(materialId, material.getVersion(), actorKey, now) != 1) {
                    throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
                }
                ragIndexJobMapper.cancelActiveByVersion(
                        currentVersion.getId(), "RESTORE_RECHECK", actorKey, now);
                versionMapper.resetIndexForRestore(currentVersion.getId(), actorKey, now);
                versionMapper.resetHiddenForRestore(
                        currentVersion.getId(), hiddenStatus.name(), actorKey, now);
                insertJob(courseId, materialId, currentVersion.getId(),
                        RagIndexJobKind.RESTORE_RECHECK, actorKey, now);

                recordAuditInTx(AuditEventType.MATERIAL_RESTORED, actor, meta, courseId,
                        "RESTORE_MATERIAL", null, materialScope(materialId, currentVersion.getId()));
                return buildDetail(materialMapper.selectByIdAny(materialId));
            });
        } catch (CourseAccessDeniedInTxException ex) {
            courseAccessService.recordAccessDenied(ex);
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        } catch (DuplicateKeyException ex) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[material][db error restoring courseId={} materialId={} err={}]",
                    courseId, materialId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    // =====================================================================================
    // 下载
    // =====================================================================================

    @Override
    public MaterialDownload downloadVersionOriginal(LoginUser actor,
                                                    Long courseId,
                                                    Long materialId,
                                                    Long versionId,
                                                    String rangeHeader,
                                                    HttpRequestMeta meta,
                                                    String requestPath) {
        courseAccessService.requireAccess(
                actor,
                courseId,
                teacherReadRequirement("DOWNLOAD_MATERIAL"),
                meta,
                requestPath
        );
        try {
            CourseMaterial material = materialMapper.selectByIdAny(materialId);
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    material != null ? material.getCourseId() : null,
                    actor,
                    RESOURCE_TYPE,
                    "DOWNLOAD_MATERIAL",
                    meta,
                    requestPath
            );
            if (material.getPurgedAt() != null) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_PURGED);
            }
            if (Boolean.TRUE.equals(material.getDeleted())) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
            }
            CourseMaterialVersion version = versionMapper.selectInMaterial(courseId, materialId, versionId);
            if (version == null) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_NOT_FOUND);
            }
            if (MaterialVersionState.PURGED.name().equals(version.getState())) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_PURGED);
            }
            CourseMaterialFile file = version.getFileId() == null ? null : fileMapper.selectById(version.getFileId());
            if (file == null) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
            }
            if (file.getPurgedAt() != null) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_PURGED);
            }
            if (file.getPurgeRequestedAt() != null) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
            }
            Path objectPath = fileStorage.findExistingObject(file.getStorageKey());
            if (objectPath == null) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
            }
            long size = file.getSizeBytes() == null ? -1L : file.getSizeBytes();
            if (size <= 0 || Files.size(objectPath) != size) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
            }
            MaterialFileFormat format = parseStoredFormat(file.getFileFormat());
            MaterialRules.RangeResult range = MaterialRules.parseRange(rangeHeader, size);
            MaterialDownload download = new MaterialDownload(
                    range.status(),
                    size,
                    range.start(),
                    range.end(),
                    version.getOriginalFileName(),
                    format,
                    range.satisfiable() ? objectPath : null
            );
            if (range.satisfiable()) {
                recordAccess(actor, "TEACHER", courseId, materialId, versionId,
                        "DOWNLOAD", range, meta, nowUtc());
            }
            return download;
        } catch (ServiceException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
        } catch (DataAccessException ex) {
            log.error("[material][db error downloading courseId={} materialId={} err={}]",
                    courseId, materialId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    // =====================================================================================
    // 内部辅助
    // =====================================================================================

    private static CourseAccessRequirement teacherWriteRequirement(String action) {
        return new CourseAccessRequirement(
                CourseMemberRole.TEACHER, false, WRITABLE_COURSE_STATUSES, action);
    }

    private static CourseAccessRequirement teacherReadRequirement(String action) {
        return new CourseAccessRequirement(CourseMemberRole.TEACHER, false, null, action);
    }

    private void validateIdempotencyKey(String idempotencyKey) {
        if (!CourseRules.isValidIdempotencyKey(idempotencyKey)) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_IDEMPOTENCY_KEY_REQUIRED);
        }
    }

    private NormalizedCreate normalizeCreate(String name,
                                             String description,
                                             String category,
                                             List<Long> knowledgePointIds) {
        String normalizedName = MaterialRules.trimToNull(name);
        if (normalizedName == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "资料名称不能为空");
        }
        if (normalizedName.length() > 200) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "资料名称不能超过 200 个字符");
        }
        String normalizedDescription = MaterialRules.trimToNull(description);
        if (normalizedDescription != null && normalizedDescription.length() > 2000) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "资料简介不能超过 2000 个字符");
        }
        MaterialCategory parsedCategory = category == null
                ? null
                : MaterialCategory.fromCode(category.strip().toUpperCase(Locale.ROOT));
        if (parsedCategory == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "资料分类不正确");
        }
        List<Long> normalizedIds = normalizeKnowledgePointIds(knowledgePointIds, true);
        return new NormalizedCreate(normalizedName, normalizedDescription, parsedCategory, normalizedIds);
    }

    private NormalizedUpdate normalizeUpdate(MaterialUpdateBO bo) {
        boolean namePresent = bo.isNamePresent();
        String name = null;
        if (namePresent) {
            name = MaterialRules.trimToNull(bo.getName());
            if (name == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "资料名称不能为空");
            }
            if (name.length() > 200) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "资料名称不能超过 200 个字符");
            }
        }
        boolean descriptionPresent = bo.isDescriptionPresent();
        String description = null;
        if (descriptionPresent) {
            description = MaterialRules.trimToNull(bo.getDescription());
            if (description != null && description.length() > 2000) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "资料简介不能超过 2000 个字符");
            }
        }
        boolean categoryPresent = bo.isCategoryPresent();
        MaterialCategory category = null;
        if (categoryPresent) {
            String raw = bo.getCategory();
            category = raw == null ? null : MaterialCategory.fromCode(raw.strip().toUpperCase(Locale.ROOT));
            if (category == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "资料分类不正确");
            }
        }
        boolean visibilityPresent = bo.isVisibilityPresent();
        MaterialVisibility visibility = null;
        if (visibilityPresent) {
            String raw = bo.getVisibility();
            visibility = raw == null ? null : MaterialVisibility.fromCode(raw.strip().toUpperCase(Locale.ROOT));
            if (visibility == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "资料可见性不正确");
            }
        }
        boolean kpPresent = bo.isKnowledgePointIdsPresent();
        List<Long> kpIds = kpPresent ? normalizeKnowledgePointIds(bo.getKnowledgePointIds(), false) : List.of();
        return new NormalizedUpdate(
                namePresent, name,
                descriptionPresent, description,
                categoryPresent, category,
                visibilityPresent, visibility,
                kpPresent, kpIds);
    }

    private static List<Long> normalizeKnowledgePointIds(List<Long> raw, boolean nullMeansEmpty) {
        if (raw == null) {
            if (nullMeansEmpty) {
                return List.of();
            }
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "knowledgePointIds 不能为空");
        }
        TreeSet<Long> ids = new TreeSet<>();
        for (Long id : raw) {
            if (id == null || id <= 0) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "knowledgePointIds 参数不正确");
            }
            ids.add(id);
        }
        return List.copyOf(ids);
    }

    private PreparedUpload prepareUpload(MultipartFile file) {
        if (file == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_REQUIRED);
        }
        if (file.isEmpty() || file.getSize() <= 0) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_EMPTY);
        }
        String sanitizedFileName = fileValidator.sanitizeFileName(file.getOriginalFilename());
        MaterialFileFormat format = fileValidator.detectFormat(sanitizedFileName);
        if (file.getSize() > format.maxBytes()) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_TOO_LARGE);
        }
        StagedMaterialFile staged = null;
        try (InputStream in = file.getInputStream()) {
            staged = fileStorage.stage(in, format);
            fileValidator.validateContent(staged.path(), format);
            MaterialHiddenContentStatus hiddenStatus = format == MaterialFileFormat.PPTX
                    ? hiddenContentInspector.inspect(staged.path()).status()
                    : MaterialHiddenContentStatus.CLEAR;
            return new PreparedUpload(sanitizedFileName, format, staged, hiddenStatus);
        } catch (ServiceException ex) {
            fileStorage.deleteStaged(staged);
            throw ex;
        } catch (IOException ex) {
            fileStorage.deleteStaged(staged);
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_FILE_INVALID);
        }
    }

    private CourseMaterial lockOwnedMaterialInTx(LoginUser actor,
                                                 Long courseId,
                                                 Long materialId,
                                                 String action,
                                                 HttpRequestMeta meta,
                                                 String requestPath) {
        CourseMaterial snapshot = materialMapper.selectByIdAny(materialId);
        if (snapshot == null || !courseId.equals(snapshot.getCourseId())) {
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    snapshot != null ? snapshot.getCourseId() : null,
                    actor,
                    RESOURCE_TYPE,
                    action,
                    meta,
                    requestPath
            );
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_FOUND);
        }
        CourseMaterial locked = materialMapper.selectByIdForUpdate(materialId);
        if (locked == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_FOUND);
        }
        return locked;
    }

    private CourseMaterialQuota lockQuotaOrCreate(Long courseId, String actorKey, LocalDateTime now) {
        CourseMaterialQuota quota = quotaMapper.selectByCourseIdForUpdate(courseId);
        if (quota == null) {
            quota = new CourseMaterialQuota();
            quota.setCourseId(courseId);
            quota.setQuotaBytes(materialProperties.getDefaultQuotaBytes());
            quota.setUsedBytes(0L);
            quota.setVersion(1);
            quota.setCreator(actorKey);
            quota.setCreateTime(now);
            quota.setUpdater(actorKey);
            quota.setUpdateTime(now);
            quotaMapper.insertQuota(quota);
            quota.setUsedBytes(0L);
        }
        return quota;
    }

    private static void checkQuota(CourseMaterialQuota quota, long addBytes) {
        long limit = quota.getQuotaBytes() == null ? 0L : quota.getQuotaBytes();
        long used = quota.getUsedBytes() == null ? 0L : quota.getUsedBytes();
        if (addBytes > limit - used) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_QUOTA_EXCEEDED);
        }
    }

    private void validateNewKnowledgePoints(Long courseId, List<Long> ids) {
        if (ids == null || ids.isEmpty()) {
            return;
        }
        List<KnowledgePoint> found = knowledgePointMapper.selectAnyByIds(ids);
        Map<Long, KnowledgePoint> byId = new HashMap<>();
        if (found != null) {
            for (KnowledgePoint kp : found) {
                if (kp != null && kp.getId() != null) {
                    byId.put(kp.getId(), kp);
                }
            }
        }
        for (Long id : ids) {
            KnowledgePoint kp = byId.get(id);
            if (kp == null
                    || Boolean.TRUE.equals(kp.getDeleted())
                    || !Objects.equals(courseId, kp.getCourseId())
                    || !KnowledgeNodeType.POINT.name().equals(kp.getNodeType())
                    || !KnowledgePointStatus.ACTIVE.name().equals(kp.getStatus())) {
                throw new ServiceException(
                        GlobalErrorCodeConstants.BAD_REQUEST, "关联知识点不存在、已停用或不属于本课程");
            }
        }
    }

    private void ensureCurrentVersionOpenableForAllCourse(CourseMaterial material) {
        Long currentVersionId = material.getCurrentVersionId();
        if (currentVersionId == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
        }
        CourseMaterialVersion currentVersion = versionMapper.selectInMaterial(
                material.getCourseId(), material.getId(), currentVersionId);
        if (currentVersion == null) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
        }
        if (!MaterialVersionGuard.isOpenableForStudents(currentVersion)) {
            if (MaterialHiddenContentStatus.INDETERMINATE.name().equals(currentVersion.getHiddenContentStatus())) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_HIDDEN_CONTENT_INDETERMINATE);
            }
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_HIDDEN_CONTENT_UNCONFIRMED);
        }
        CourseMaterialFile file = currentVersion.getFileId() == null
                ? null
                : fileMapper.selectById(currentVersion.getFileId());
        if (file == null
                || file.getPurgedAt() != null
                || file.getPurgeRequestedAt() != null
                || !fileStorage.exists(file.getStorageKey())) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
        }
    }

    private void insertJob(Long courseId,
                           Long materialId,
                           Long versionId,
                           RagIndexJobKind kind,
                           String actorKey,
                           LocalDateTime now) {
        RagIndexJob job = new RagIndexJob();
        job.setCourseId(courseId);
        job.setMaterialId(materialId);
        job.setVersionId(versionId);
        job.setJobKind(kind.name());
        job.setStatus(RagIndexJobStatus.PENDING.name());
        job.setRetryCount(0);
        job.setMaxRetries(3);
        job.setVersion(1);
        job.setCreator(actorKey);
        job.setCreateTime(now);
        job.setUpdater(actorKey);
        job.setUpdateTime(now);
        ragIndexJobMapper.insertJob(job);
    }

    private MaterialListItemVO toListItem(MaterialListRow row) {
        MaterialVersionSummaryVO currentVersion = null;
        if (row.getVersionId() != null) {
            currentVersion = new MaterialVersionSummaryVO(
                    String.valueOf(row.getVersionId()),
                    row.getVersionNo(),
                    row.getOriginalFileName(),
                    row.getFileFormat(),
                    row.getSizeBytes(),
                    row.getIndexStatus(),
                    row.getHiddenContentStatus(),
                    row.getHiddenConfirmedAt() != null,
                    UtcTimeUtils.formatUtc(row.getHiddenConfirmedAt()),
                    row.getFailureCode()
            );
        }
        return new MaterialListItemVO(
                String.valueOf(row.getId()),
                row.getName(),
                row.getDescription(),
                row.getCategory(),
                row.getVisibility(),
                row.getVersion(),
                Boolean.TRUE.equals(row.getDeleted()),
                UtcTimeUtils.formatUtc(row.getDeletedAt()),
                UtcTimeUtils.formatUtc(row.getUpdateTime()),
                currentVersion
        );
    }

    private MaterialDetailVO buildDetail(CourseMaterial material) {
        List<CourseMaterialVersion> versions = versionMapper.selectByMaterialId(material.getId());
        List<MaterialKnowledgePointRow> kpRows = knowledgePointLinkMapper.selectKnowledgePointRows(
                material.getCourseId(), material.getId(), false);
        List<MaterialVersionVO> versionVOs = new ArrayList<>(versions.size());
        for (CourseMaterialVersion version : versions) {
            CourseMaterialFile file = version.getFileId() == null ? null : fileMapper.selectById(version.getFileId());
            versionVOs.add(new MaterialVersionVO(
                    String.valueOf(version.getId()),
                    version.getVersionNo(),
                    version.getOriginalFileName(),
                    file != null ? file.getFileFormat() : null,
                    file != null ? file.getSizeBytes() : null,
                    version.getState(),
                    version.getIndexStatus(),
                    version.getHiddenContentStatus(),
                    version.getHiddenConfirmedBy() != null && version.getHiddenConfirmedAt() != null,
                    UtcTimeUtils.formatUtc(version.getHiddenConfirmedAt()),
                    version.getFailureCode(),
                    MaterialRules.sanitizeFailureReason(version.getFailureReason()),
                    UtcTimeUtils.formatUtc(version.getCreateTime())
            ));
        }
        List<MaterialKnowledgePointVO> kpVOs = new ArrayList<>(kpRows.size());
        for (MaterialKnowledgePointRow row : kpRows) {
            kpVOs.add(new MaterialKnowledgePointVO(
                    String.valueOf(row.getId()), row.getName(), row.getStatus()));
        }
        return new MaterialDetailVO(
                String.valueOf(material.getId()),
                material.getName(),
                material.getDescription(),
                material.getCategory(),
                material.getVisibility(),
                material.getVersion(),
                Boolean.TRUE.equals(material.getDeleted()),
                UtcTimeUtils.formatUtc(material.getDeletedAt()),
                UtcTimeUtils.formatUtc(material.getPurgedAt()),
                UtcTimeUtils.formatUtc(material.getCreateTime()),
                UtcTimeUtils.formatUtc(material.getUpdateTime()),
                material.getCurrentVersionId() == null ? null : String.valueOf(material.getCurrentVersionId()),
                versionVOs,
                kpVOs
        );
    }

    private void recordAccess(LoginUser actor,
                              String actorRole,
                              Long courseId,
                              Long materialId,
                              Long versionId,
                              String accessType,
                              MaterialRules.RangeResult range,
                              HttpRequestMeta meta,
                              LocalDateTime accessedAt) {
        try {
            CourseMaterialAccessLog entry = new CourseMaterialAccessLog();
            entry.setCourseId(courseId);
            entry.setMaterialId(materialId);
            entry.setVersionId(versionId);
            entry.setActorUserId(actor.getUserId());
            entry.setActorRole(actorRole);
            entry.setAccessType(accessType);
            if (range != null && range.partial()) {
                entry.setRangeStart(range.start());
                entry.setRangeEnd(range.end());
            }
            entry.setClientType(actor.getClientType());
            entry.setIpAddress(AuditLogService.sanitizeIp(meta != null ? meta.clientIp() : null));
            entry.setAccessedAt(accessedAt);
            accessLogMapper.insertLog(entry);
        } catch (Exception ex) {
            log.warn("[material-access][insert failed err={}]", ex.getClass().getSimpleName());
        }
    }

    private void recordAuditInTx(AuditEventType eventType,
                                 LoginUser actor,
                                 HttpRequestMeta meta,
                                 Long courseId,
                                 String action,
                                 String reasonCode,
                                 String scope) {
        Map<String, Object> detail = baseAuditDetail(courseId, action, scope);
        auditLogService.recordInCurrentTx(
                eventType,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                clientIp(meta),
                true,
                reasonCode,
                detail
        );
    }

    private Map<String, Object> baseAuditDetail(Long courseId, String action, String scope) {
        Map<String, Object> detail = new LinkedHashMap<>();
        if (courseId != null) {
            detail.put("courseId", String.valueOf(courseId));
        }
        detail.put("action", action);
        detail.put("resourceType", RESOURCE_TYPE);
        detail.put("scope", scope);
        return detail;
    }

    private static String materialScope(Long materialId, Long versionId) {
        String base = "MATERIAL:" + materialId;
        return versionId == null ? base : base + ":VERSION:" + versionId;
    }

    private static String clientIp(HttpRequestMeta meta) {
        return meta != null ? meta.clientIp() : null;
    }

    private static boolean isActiveIdempotency(CourseMaterialIdempotency record, LocalDateTime now) {
        return record.getExpiresAt() != null && record.getExpiresAt().isAfter(now);
    }

    private static String duplicateKeyHint(Throwable throwable) {
        StringBuilder sb = new StringBuilder();
        Throwable cursor = throwable;
        int depth = 0;
        while (cursor != null && depth < 8) {
            if (cursor.getMessage() != null) {
                sb.append(cursor.getMessage().toLowerCase(Locale.ROOT)).append(' ');
            }
            cursor = cursor.getCause();
            depth++;
        }
        return sb.toString();
    }

    private void cleanupCommitted(StoredMaterialFile stored) {
        if (stored != null) {
            fileStorage.deleteStored(stored.storageKey());
        }
    }

    private MaterialFileFormat parseStoredFormat(String raw) {
        try {
            return MaterialFileFormat.valueOf(raw);
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
        }
    }

    private static MaterialCategory parseOptionalCategory(String raw) {
        String trimmed = MaterialRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        MaterialCategory category = MaterialCategory.fromCode(trimmed.toUpperCase(Locale.ROOT));
        if (category == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "分类参数不正确");
        }
        return category;
    }

    private static MaterialVisibility parseOptionalVisibility(String raw) {
        String trimmed = MaterialRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        MaterialVisibility visibility = MaterialVisibility.fromCode(trimmed.toUpperCase(Locale.ROOT));
        if (visibility == null) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "可见性参数不正确");
        }
        return visibility;
    }

    private static MaterialIndexStatus parseOptionalIndexStatus(String raw) {
        String trimmed = MaterialRules.trimToNull(raw);
        if (trimmed == null) {
            return null;
        }
        try {
            return MaterialIndexStatus.valueOf(trimmed.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "索引状态参数不正确");
        }
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
