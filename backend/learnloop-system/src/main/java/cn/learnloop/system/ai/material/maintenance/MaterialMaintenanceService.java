package cn.learnloop.system.ai.material.maintenance;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterial;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialFile;
import cn.learnloop.system.ai.material.domain.entity.CourseMaterialVersion;
import cn.learnloop.system.ai.material.mapper.CourseMaterialAccessLogMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialFileMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialIdempotencyMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialQuotaMapper;
import cn.learnloop.system.ai.material.mapper.CourseMaterialVersionMapper;
import cn.learnloop.system.ai.material.mapper.RagIndexJobMapper;
import cn.learnloop.system.ai.material.service.MaterialPurgeEvent;
import cn.learnloop.system.ai.material.service.MaterialPurgeHook;
import cn.learnloop.system.ai.material.storage.MaterialFileStorage;
import cn.learnloop.system.ai.material.storage.MaterialProperties;
import cn.learnloop.system.ai.material.storage.StoredObjectInfo;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 课程资料维护：到期回收站标记、文件物理清理、幂等记录/访问日志过期清理与孤儿文件清理。
 *
 * <p>物理文件删除在短事务内完成提交后校验；任何数据库回滚都会保留未清理记录，下次运行时按缺失物理文件继续推进。
 * 审计仅记录计数与资源标识，不记录原始文件名、存储路径或隐藏内容正文。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MaterialMaintenanceService {

    private static final String SYSTEM_ACTOR = "material-maintenance";
    private static final String PURGE_FAILURE_CODE = "MATERIAL_PURGE_FAILED";

    private final MaterialProperties properties;
    private final MaterialFileStorage fileStorage;
    private final CourseMaterialMapper materialMapper;
    private final CourseMaterialFileMapper fileMapper;
    private final CourseMaterialVersionMapper versionMapper;
    private final CourseMaterialQuotaMapper quotaMapper;
    private final CourseMaterialIdempotencyMapper idempotencyMapper;
    private final CourseMaterialAccessLogMapper accessLogMapper;
    private final RagIndexJobMapper ragIndexJobMapper;
    private final AuditLogService auditLogService;
    private final ObjectProvider<MaterialPurgeHook> purgeHooksProvider;
    private final PlatformTransactionManager transactionManager;
    private final Clock clock;

    public MaterialMaintenanceResult runOnce() {
        LocalDateTime now = nowUtc();
        int purgeRequestsMarked = markDuePurgeRequests(now);
        PurgeStats purgeStats = purgeRequestedFiles(now);
        int idempotencyDeleted = cleanupExpiredIdempotency(now);
        int accessLogsDeleted = cleanupExpiredAccessLogs(now);
        Instant orphanCutoff = clock.instant().minus(properties.getOrphanRetention());
        OrphanStats orphanStats = cleanupOrphanObjects(orphanCutoff);

        return new MaterialMaintenanceResult(
                purgeRequestsMarked,
                purgeStats.filesPurged(),
                purgeStats.materialsPurged(),
                purgeStats.failures(),
                idempotencyDeleted,
                accessLogsDeleted,
                orphanStats.objectsDeleted(),
                orphanStats.stagingDeleted());
    }

    private int markDuePurgeRequests(LocalDateTime now) {
        LocalDateTime deletedBefore = now.minus(properties.getTrashRetention());
        int batchSize = batchSize();
        int maxBatches = maxBatchesPerRun();
        Set<Long> attempted = new HashSet<>();
        int total = 0;
        for (int batch = 0; batch < maxBatches; batch++) {
            List<Long> ids = materialMapper.selectMaterialIdsDueForPurge(deletedBefore, batchSize);
            if (ids.isEmpty()) {
                break;
            }
            int progressed = 0;
            for (Long materialId : ids) {
                if (!attempted.add(materialId)) {
                    continue;
                }
                try {
                    Integer marked = new TransactionTemplate(transactionManager).execute(status -> {
                        CourseMaterial material = materialMapper.selectByIdForUpdate(materialId);
                        if (material == null || material.getPurgedAt() != null || !Boolean.TRUE.equals(material.getDeleted())) {
                            return 0;
                        }
                        return fileMapper.markPurgeRequestedByMaterialId(materialId, now, SYSTEM_ACTOR);
                    });
                    int count = marked == null ? 0 : marked;
                    if (count > 0) {
                        total += count;
                        progressed++;
                    }
                } catch (RuntimeException ex) {
                    log.warn("material purge request marking failed: materialId={}, error={}",
                            materialId, ex.getClass().getSimpleName());
                }
            }
            if (progressed == 0 || ids.size() < batchSize) {
                break;
            }
        }
        return total;
    }

    private PurgeStats purgeRequestedFiles(LocalDateTime now) {
        int batchSize = batchSize();
        int maxBatches = maxBatchesPerRun();
        Set<Long> attempted = new HashSet<>();
        int filesPurged = 0;
        int materialsPurged = 0;
        int failures = 0;
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        for (int batch = 0; batch < maxBatches; batch++) {
            List<Long> ids = materialMapper.selectMaterialIdsPendingPurge(batchSize);
            if (ids.isEmpty()) {
                break;
            }
            int progressed = 0;
            for (Long materialId : ids) {
                if (!attempted.add(materialId)) {
                    continue;
                }
                try {
                    PurgeOutcome outcome = tx.execute(status -> purgeMaterialInTx(materialId, now));
                    if (outcome != null) {
                        filesPurged += outcome.filesPurged();
                        if (outcome.materialPurged()) {
                            materialsPurged++;
                        }
                        if (outcome.filesPurged() > 0) {
                            progressed++;
                        }
                    }
                } catch (RuntimeException ex) {
                    failures++;
                    log.warn("material purge failed: materialId={}, error={}",
                            materialId, ex.getClass().getSimpleName());
                }
            }
            if (progressed == 0 || ids.size() < batchSize) {
                break;
            }
        }
        return new PurgeStats(filesPurged, materialsPurged, failures);
    }

    private PurgeOutcome purgeMaterialInTx(Long materialId, LocalDateTime now) {
        CourseMaterial material = materialMapper.selectByIdForUpdate(materialId);
        if (material == null || material.getPurgedAt() != null || !Boolean.TRUE.equals(material.getDeleted())) {
            return new PurgeOutcome(0, false);
        }
        List<CourseMaterialFile> readyFiles = fileMapper.selectPurgeReadyFilesForMaterial(materialId);
        int filesPurged = 0;
        boolean blocked = false;
        for (CourseMaterialFile file : readyFiles) {
            if (file.getPurgedAt() != null) {
                continue;
            }
            if (ragIndexJobMapper.countActiveByFileId(file.getId()) > 0
                    || fileMapper.countUnpurgedReferencesForFileExcludingMaterial(file.getId(), materialId) > 0) {
                blocked = true;
                continue;
            }
            Path existing = fileStorage.findExistingObject(file.getStorageKey());
            if (existing != null && !fileStorage.deleteStored(file.getStorageKey())) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
            }
            int updated = fileMapper.markPurged(file.getId(), now, SYSTEM_ACTOR);
            if (updated == 1) {
                filesPurged++;
                long sizeBytes = file.getSizeBytes() == null ? 0L : Math.max(0L, file.getSizeBytes());
                if (sizeBytes > 0) {
                    quotaMapper.releaseUsed(material.getCourseId(), sizeBytes, SYSTEM_ACTOR, now);
                }
            }
        }

        List<CourseMaterialFile> allFiles = fileMapper.selectFilesForMaterial(materialId);
        boolean allFilesPurged = !allFiles.isEmpty()
                && allFiles.stream().allMatch(file -> file.getPurgedAt() != null);
        if (blocked || !allFilesPurged) {
            return new PurgeOutcome(filesPurged, false);
        }

        List<CourseMaterialVersion> versions = versionMapper.selectByMaterialId(materialId);
        List<Long> versionIds = versions.stream().map(CourseMaterialVersion::getId).toList();
        versionMapper.markPurgedByMaterialId(materialId, SYSTEM_ACTOR, now);
        int materialUpdated = materialMapper.markPurged(materialId, now, SYSTEM_ACTOR);
        if (materialUpdated != 1) {
            throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_VERSION_CONFLICT);
        }
        MaterialPurgeEvent event = new MaterialPurgeEvent(
                material.getCourseId(),
                materialId,
                versionIds,
                material.getCurrentVersionId(),
                material.getName());
        for (MaterialPurgeHook hook : purgeHooksProvider.orderedStream().toList()) {
            hook.onMaterialPurgedInTx(event);
        }
        recordPurgeAudit(material);
        return new PurgeOutcome(filesPurged, true);
    }

    private void recordPurgeAudit(CourseMaterial material) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("courseId", String.valueOf(material.getCourseId()));
        detail.put("action", "PURGE_MATERIAL");
        detail.put("resourceType", "MATERIAL");
        detail.put("scope", "MATERIAL:" + material.getId());
        auditLogService.recordInCurrentTx(
                AuditEventType.MATERIAL_PURGED,
                null,
                null,
                null,
                null,
                null,
                true,
                "TRASH_EXPIRED_OR_COURSE_DELETED",
                detail);
    }

    private int cleanupExpiredIdempotency(LocalDateTime now) {
        int total = 0;
        for (int batch = 0; batch < maxBatchesPerRun(); batch++) {
            int deleted = idempotencyMapper.deleteExpired(now, batchSize());
            total += deleted;
            if (deleted < batchSize()) {
                break;
            }
        }
        return total;
    }

    private int cleanupExpiredAccessLogs(LocalDateTime now) {
        LocalDateTime cutoff = now.minus(properties.getAccessLogRetention());
        int total = 0;
        for (int batch = 0; batch < maxBatchesPerRun(); batch++) {
            int deleted = accessLogMapper.deleteOlderThan(cutoff, batchSize());
            total += deleted;
            if (deleted < batchSize()) {
                break;
            }
        }
        return total;
    }

    private OrphanStats cleanupOrphanObjects(Instant cutoff) {
        int objectsDeleted = 0;
        try {
            List<StoredObjectInfo> candidates = fileStorage.listStoredOlderThan(cutoff);
            for (StoredObjectInfo candidate : candidates) {
                try {
                    if (fileMapper.countUnpurgedByStorageKey(candidate.storageKey()) > 0
                            || fileMapper.countActiveJobsForStorageKey(candidate.storageKey()) > 0) {
                        continue;
                    }
                    if (fileStorage.deleteStored(candidate.storageKey())) {
                        objectsDeleted++;
                    }
                } catch (RuntimeException ex) {
                    log.warn("material orphan cleanup skipped one object: error={}", ex.getClass().getSimpleName());
                }
            }
        } catch (RuntimeException ex) {
            log.warn("material orphan cleanup scan failed: error={}", ex.getClass().getSimpleName());
        }
        int stagingDeleted = 0;
        try {
            stagingDeleted = fileStorage.purgeStagingOlderThan(cutoff);
        } catch (RuntimeException ex) {
            log.warn("material staging cleanup failed: error={}", ex.getClass().getSimpleName());
        }
        return new OrphanStats(objectsDeleted, stagingDeleted);
    }

    private LocalDateTime nowUtc() {
        return LocalDateTime.now(clock.withZone(ZoneOffset.UTC)).truncatedTo(ChronoUnit.MICROS);
    }

    private int batchSize() {
        return Math.max(1, properties.getMaintenance().getBatchSize());
    }

    private int maxBatchesPerRun() {
        return Math.max(1, properties.getMaintenance().getMaxBatchesPerRun());
    }

    private record PurgeOutcome(int filesPurged, boolean materialPurged) {
    }

    private record PurgeStats(int filesPurged, int materialsPurged, int failures) {
    }

    private record OrphanStats(int objectsDeleted, int stagingDeleted) {
    }
}
