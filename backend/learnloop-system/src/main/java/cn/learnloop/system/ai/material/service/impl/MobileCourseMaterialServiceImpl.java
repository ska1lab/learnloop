package cn.learnloop.system.ai.material.service.impl;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.material.domain.bo.MaterialPageFilter;
import cn.learnloop.system.ai.material.domain.bo.MobileMaterialPageQueryBO;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialAccessLog;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialFile;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.domain.enums.MaterialCategory;
import cn.learnloop.system.ai.material.domain.enums.MaterialFileFormat;
import cn.learnloop.system.ai.material.domain.enums.MaterialVersionState;
import cn.learnloop.system.ai.material.domain.enums.MaterialVisibility;
import cn.learnloop.system.ai.material.domain.vo.MaterialKnowledgePointRow;
import cn.learnloop.system.ai.material.domain.vo.MaterialKnowledgePointVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialListRow;
import cn.learnloop.system.ai.material.domain.vo.MobileMaterialDetailVO;
import cn.learnloop.system.ai.material.domain.vo.MobileMaterialListItemVO;
import cn.learnloop.system.ai.material.mapper.CourseMaterialAccessLogMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialFileMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialKnowledgePointMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.service.IMobileCourseMaterialService;
import cn.learnloop.system.ai.material.service.MaterialDownload;
import cn.learnloop.system.ai.material.service.MaterialRules;
import cn.learnloop.system.ai.material.service.MaterialVersionGuard;
import cn.learnloop.system.ai.material.storage.MaterialFileStorage;
import cn.learnloop.system.course.domain.entity.Course;
import cn.learnloop.system.course.domain.enums.CourseMemberRole;
import cn.learnloop.system.course.domain.enums.CourseStatus;
import cn.learnloop.system.course.service.access.CourseAccessContext;
import cn.learnloop.system.course.service.access.CourseAccessRequirement;
import cn.learnloop.system.course.service.access.CourseAccessService;
import cn.learnloop.system.course.service.lifecycle.CourseRules;
import cn.learnloop.system.system.service.UtcTimeUtils;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Mobile H5 学生端课程资料只读查阅实现（M3-E03）。
 * <p>先按学生角色复核课程成员与课程状态（筹备中统一 403），再加载资料，
 * 任何列表/总数/详情/下载均要求：未删除、未清理、ALL_COURSE、当前版本且可向学生开放；
 * 旧版本、教师资料、归档前不可见情形一律 403 并独立记录访问拒绝审计。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MobileCourseMaterialServiceImpl implements IMobileCourseMaterialService {

    private static final String RESOURCE_TYPE = "MATERIAL";

    private final CourseAccessService courseAccessService;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialFileMapper fileMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final CourseMaterialKnowledgePointMapper knowledgePointLinkMapper;
    private final CourseMaterialAccessLogMapper accessLogMapper;
    private final MaterialFileStorage fileStorage;
    private final Clock clock;

    @Override
    public PageResult<MobileMaterialListItemVO> pageMaterials(LoginUser actor,
                                                              Long courseId,
                                                              MobileMaterialPageQueryBO query,
                                                              HttpRequestMeta meta,
                                                              String requestPath) {
        requireStudentRead(actor, courseId, "MOBILE_LIST_MATERIALS", meta, requestPath);
        MobileMaterialPageQueryBO safeQuery = query != null ? query : new MobileMaterialPageQueryBO();
        int pageNo = safeQuery.getPageNo() == null ? 1 : safeQuery.getPageNo();
        int pageSize = safeQuery.getPageSize() == null ? 10 : safeQuery.getPageSize();
        if (pageNo < 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "页码最小值为 1");
        }
        if (pageSize < 1 || pageSize > 100) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "每页条数必须在 1 到 100 之间");
        }
        MaterialPageFilter filter = new MaterialPageFilter();
        filter.setScope("STUDENT");
        filter.setCourseId(courseId);
        String keyword = MaterialRules.trimToNull(safeQuery.getKeyword());
        if (keyword != null) {
            if (keyword.length() > 100) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "搜索关键词不能超过 100 个字符");
            }
            filter.setKeywordPattern(CourseRules.escapeLikePattern(keyword));
        }
        String rawCategory = MaterialRules.trimToNull(safeQuery.getCategory());
        if (rawCategory != null) {
            MaterialCategory category = MaterialCategory.fromCode(rawCategory.toUpperCase(Locale.ROOT));
            if (category == null) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "分类参数不正确");
            }
            filter.setCategory(category.name());
        }
        if (safeQuery.getKnowledgePointId() != null) {
            if (safeQuery.getKnowledgePointId() <= 0) {
                throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "knowledgePointId 参数不正确");
            }
            filter.setKnowledgePointId(safeQuery.getKnowledgePointId());
        }

        try {
            long total = materialMapper.countMaterials(filter);
            if (total <= 0) {
                return new PageResult<>(List.of(), 0L);
            }
            long offset = (long) (pageNo - 1) * pageSize;
            List<MaterialListRow> rows = materialMapper.selectMaterialPage(filter, offset, pageSize);
            List<MobileMaterialListItemVO> list = new ArrayList<>(rows.size());
            for (MaterialListRow row : rows) {
                list.add(new MobileMaterialListItemVO(
                        String.valueOf(row.getId()),
                        row.getName(),
                        row.getDescription(),
                        row.getCategory(),
                        row.getVersionId() != null ? String.valueOf(row.getVersionId()) : null,
                        row.getVersionNo(),
                        row.getOriginalFileName(),
                        row.getFileFormat(),
                        row.getSizeBytes(),
                        UtcTimeUtils.formatUtc(row.getUpdateTime())
                ));
            }
            return new PageResult<>(list, total);
        } catch (DataAccessException ex) {
            log.error("[mobile-material][db error listing courseId={} err={}]",
                    courseId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public MobileMaterialDetailVO getMaterialDetail(LoginUser actor,
                                                    Long courseId,
                                                    Long materialId,
                                                    HttpRequestMeta meta,
                                                    String requestPath) {
        CourseAccessContext ctx = requireStudentRead(
                actor, courseId, "MOBILE_QUERY_MATERIAL", meta, requestPath);
        try {
            CourseMaterial material = materialMapper.selectByIdAny(materialId);
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    material != null ? material.getCourseId() : null,
                    actor,
                    RESOURCE_TYPE,
                    "MOBILE_QUERY_MATERIAL",
                    meta,
                    requestPath
            );
            CourseMaterialVersion currentVersion = requireStudentVisibleCurrentVersion(
                    actor, ctx, courseId, material, "MOBILE_QUERY_MATERIAL", meta, requestPath);
            CourseMaterialFile file = currentVersion.getFileId() == null
                    ? null
                    : fileMapper.selectById(currentVersion.getFileId());
            if (file == null
                    || file.getPurgedAt() != null
                    || file.getPurgeRequestedAt() != null
                    || fileStorage.findExistingObject(file.getStorageKey()) == null) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
            }
            List<MaterialKnowledgePointRow> kpRows = knowledgePointLinkMapper.selectKnowledgePointRows(
                    courseId, materialId, true);
            List<MaterialKnowledgePointVO> kpVOs = new ArrayList<>(kpRows.size());
            for (MaterialKnowledgePointRow row : kpRows) {
                kpVOs.add(new MaterialKnowledgePointVO(
                        String.valueOf(row.getId()), row.getName(), row.getStatus()));
            }
            return new MobileMaterialDetailVO(
                    String.valueOf(material.getId()),
                    material.getName(),
                    material.getDescription(),
                    material.getCategory(),
                    material.getVersion(),
                    String.valueOf(currentVersion.getId()),
                    currentVersion.getVersionNo(),
                    currentVersion.getOriginalFileName(),
                    file.getFileFormat(),
                    file.getSizeBytes(),
                    UtcTimeUtils.formatUtc(material.getUpdateTime()),
                    kpVOs
            );
        } catch (ServiceException ex) {
            throw ex;
        } catch (DataAccessException ex) {
            log.error("[mobile-material][db error querying detail courseId={} materialId={} err={}]",
                    courseId, materialId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    @Override
    public MaterialDownload downloadVersionOriginal(LoginUser actor,
                                                    Long courseId,
                                                    Long materialId,
                                                    Long versionId,
                                                    String rangeHeader,
                                                    HttpRequestMeta meta,
                                                    String requestPath) {
        CourseAccessContext ctx = requireStudentRead(
                actor, courseId, "MOBILE_DOWNLOAD_MATERIAL", meta, requestPath);
        try {
            CourseMaterial material = materialMapper.selectByIdAny(materialId);
            courseAccessService.verifyResourceBelongsToCourse(
                    courseId,
                    material != null ? material.getCourseId() : null,
                    actor,
                    RESOURCE_TYPE,
                    "MOBILE_DOWNLOAD_MATERIAL",
                    meta,
                    requestPath
            );
            requireStudentMaterialVisible(actor, ctx, courseId, material, "MOBILE_DOWNLOAD_MATERIAL", meta, requestPath);
            if (material.getCurrentVersionId() == null || versionId == null
                    || !material.getCurrentVersionId().equals(versionId)) {
                denyMaterial(actor, ctx, courseId, "MOBILE_DOWNLOAD_MATERIAL",
                        "MATERIAL_VERSION_NOT_CURRENT", meta, requestPath);
            }
            CourseMaterialVersion version = versionMapper.selectInMaterial(courseId, materialId, versionId);
            if (version == null) {
                denyMaterial(actor, ctx, courseId, "MOBILE_DOWNLOAD_MATERIAL",
                        "MATERIAL_VERSION_NOT_CURRENT", meta, requestPath);
            }
            if (!MaterialVersionState.CURRENT.name().equals(version.getState())
                    || !MaterialVersionGuard.isOpenableForStudents(version)) {
                denyMaterial(actor, ctx, courseId, "MOBILE_DOWNLOAD_MATERIAL",
                        "MATERIAL_NOT_OPENABLE", meta, requestPath);
            }
            CourseMaterialFile file = version.getFileId() == null ? null : fileMapper.selectById(version.getFileId());
            if (file == null) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
            }
            if (file.getPurgedAt() != null) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_NOT_AVAILABLE);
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
                recordAccess(actor, "STUDENT", courseId, materialId, versionId,
                        "DOWNLOAD", range, meta, nowUtc());
            }
            return download;
        } catch (ServiceException ex) {
            throw ex;
        } catch (IOException ex) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
        } catch (DataAccessException ex) {
            log.error("[mobile-material][db error downloading courseId={} materialId={} err={}]",
                    courseId, materialId, ex.getClass().getSimpleName());
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE);
        }
    }

    private CourseAccessContext requireStudentRead(LoginUser actor,
                                                   Long courseId,
                                                   String action,
                                                   HttpRequestMeta meta,
                                                   String requestPath) {
        CourseAccessContext ctx = courseAccessService.requireAccess(
                actor,
                courseId,
                new CourseAccessRequirement(CourseMemberRole.STUDENT, false, null, action),
                meta,
                requestPath
        );
        CourseStatus status = CourseStatus.fromCode(ctx.course().getStatus());
        if (status != CourseStatus.ONGOING && status != CourseStatus.ARCHIVED) {
            courseAccessService.recordAccessDenied(
                    actor,
                    courseId,
                    ctx.course().getCourseNo(),
                    action,
                    CourseAccessService.REASON_COURSE_NOT_ACCESSIBLE,
                    meta,
                    requestPath,
                    null
            );
            throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
        }
        return ctx;
    }

    private void requireStudentMaterialVisible(LoginUser actor,
                                               CourseAccessContext ctx,
                                               Long courseId,
                                               CourseMaterial material,
                                               String action,
                                               HttpRequestMeta meta,
                                               String requestPath) {
        if (material == null
                || Boolean.TRUE.equals(material.getDeleted())
                || material.getPurgedAt() != null
                || !MaterialVisibility.ALL_COURSE.name().equals(material.getVisibility())) {
            denyMaterial(actor, ctx, courseId, action, "MATERIAL_NOT_VISIBLE", meta, requestPath);
        }
    }

    private CourseMaterialVersion requireStudentVisibleCurrentVersion(LoginUser actor,
                                                                      CourseAccessContext ctx,
                                                                      Long courseId,
                                                                      CourseMaterial material,
                                                                      String action,
                                                                      HttpRequestMeta meta,
                                                                      String requestPath) {
        requireStudentMaterialVisible(actor, ctx, courseId, material, action, meta, requestPath);
        if (material.getCurrentVersionId() == null) {
            denyMaterial(actor, ctx, courseId, action, "MATERIAL_NOT_OPENABLE", meta, requestPath);
        }
        CourseMaterialVersion version = versionMapper.selectInMaterial(
                courseId, material.getId(), material.getCurrentVersionId());
        if (version == null
                || !MaterialVersionState.CURRENT.name().equals(version.getState())
                || !MaterialVersionGuard.isOpenableForStudents(version)) {
            denyMaterial(actor, ctx, courseId, action, "MATERIAL_NOT_OPENABLE", meta, requestPath);
        }
        return version;
    }

    private void denyMaterial(LoginUser actor,
                              CourseAccessContext ctx,
                              Long courseId,
                              String action,
                              String reasonCode,
                              HttpRequestMeta meta,
                              String requestPath) {
        courseAccessService.recordAccessDenied(
                actor,
                courseId,
                ctx != null && ctx.course() != null ? ctx.course().getCourseNo() : null,
                action,
                reasonCode,
                meta,
                requestPath,
                RESOURCE_TYPE
        );
        throw new ServiceException(GlobalErrorCodeConstants.FORBIDDEN);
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

    private static MaterialFileFormat parseStoredFormat(String raw) {
        try {
            return MaterialFileFormat.valueOf(raw);
        } catch (IllegalArgumentException | NullPointerException ex) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
        }
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }
}
