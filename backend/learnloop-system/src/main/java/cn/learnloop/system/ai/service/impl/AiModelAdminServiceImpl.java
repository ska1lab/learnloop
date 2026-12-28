package cn.learnloop.system.ai.service.impl;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.AiErrorCodeConstants;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.domain.bo.ActivateAiModelVersionBO;
import cn.learnloop.system.ai.domain.bo.AiModelVersionFieldsBO;
import cn.learnloop.system.ai.domain.bo.CreateAiModelConfigBO;
import cn.learnloop.system.ai.domain.bo.CreateAiModelConfigVersionBO;
import cn.learnloop.system.ai.domain.bo.DisableAiModelConfigBO;
import cn.learnloop.system.ai.domain.bo.EmergencyDisableBO;
import cn.learnloop.system.ai.domain.bo.EmergencyRestoreBO;
import cn.learnloop.system.ai.domain.bo.TestAiModelVersionBO;
import cn.learnloop.system.ai.domain.bo.UpdateAiModelConfigMetaBO;
import cn.learnloop.system.ai.domain.entity.AiEmbeddingSpace;
import cn.learnloop.system.ai.domain.entity.AiIdempotencyRecord;
import cn.learnloop.system.ai.domain.entity.AiModelConfig;
import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.entity.AiRuntimeControl;
import cn.learnloop.system.ai.domain.enums.AiCredentialAction;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.domain.enums.AiReasoningCompat;
import cn.learnloop.system.ai.domain.vo.AiModelConfigDetailVO;
import cn.learnloop.system.ai.domain.vo.AiModelConfigListVO;
import cn.learnloop.system.ai.domain.vo.AiModelConfigSummaryVO;
import cn.learnloop.system.ai.domain.vo.AiModelTestResultVO;
import cn.learnloop.system.ai.domain.vo.AiModelVersionVO;
import cn.learnloop.system.ai.mapper.AiEmbeddingSpaceMapper;
import cn.learnloop.system.ai.mapper.AiIdempotencyRecordMapper;
import cn.learnloop.system.ai.mapper.AiModelConfigMapper;
import cn.learnloop.system.ai.mapper.AiModelConfigVersionMapper;
import cn.learnloop.system.ai.mapper.AiRuntimeControlMapper;
import cn.learnloop.system.ai.service.IAiModelAdminService;
import cn.learnloop.system.ai.service.model.AiConnectivityTester;
import cn.learnloop.system.ai.service.model.AiCredentialCipher;
import cn.learnloop.system.ai.service.model.AiCredentialUnavailableException;
import cn.learnloop.system.ai.service.model.AiOutboundPolicy;
import cn.learnloop.system.ai.service.model.AiSpaceKey;
import cn.learnloop.system.ai.service.model.AiTargetRejectedException;
import cn.learnloop.system.ai.service.model.DynamicAiModelRegistry;
import cn.learnloop.system.ai.service.model.EmbeddingSpaceSwitchContext;
import cn.learnloop.system.ai.service.model.EmbeddingSpaceSwitchSupport;
import cn.learnloop.system.ai.service.model.EncryptedCredential;
import cn.learnloop.system.system.domain.enums.AuditEventType;
import cn.learnloop.system.system.service.auth.AuditLogService;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import cn.learnloop.system.system.service.user.ManagementScopeGuard;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * 动态模型配置管理实现：独立管理员校验、版本草稿/测试/启用、向量空间门禁、幂等与脱敏审计。
 */
@Slf4j
@Service
public class AiModelAdminServiceImpl implements IAiModelAdminService {

    private static final String IDEMPOTENCY_OPERATION = "AI_MODEL_CONNECTIVITY_TEST";
    private static final Pattern IDEMPOTENCY_KEY_PATTERN = Pattern.compile("^[\\x21-\\x7E]{1,128}$");
    private static final Pattern INPUT_VERSION_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{1,32}$");
    private static final int MAX_ROWS_OUTBOX_BATCH = 50;
    static final int MIN_EMBEDDING_DIMENSIONS = 128;
    static final int MAX_EMBEDDING_DIMENSIONS = 4096;
    static final int MIN_EMBEDDING_MAX_INPUT_LENGTH = 200;
    static final int MAX_EMBEDDING_MAX_INPUT_LENGTH = 1_000_000;

    private final AiModelConfigMapper configMapper;
    private final AiModelConfigVersionMapper versionMapper;
    private final AiEmbeddingSpaceMapper spaceMapper;
    private final AiRuntimeControlMapper runtimeControlMapper;
    private final AiIdempotencyRecordMapper idempotencyMapper;
    private final AuditLogService auditLogService;
    private final ManagementScopeGuard managementScopeGuard;
    private final AiCredentialCipher credentialCipher;
    private final AiOutboundPolicy outboundPolicy;
    private final AiConnectivityTester connectivityTester;
    private final DynamicAiModelRegistry registry;
    private final ObjectProvider<EmbeddingSpaceSwitchSupport> switchSupportProvider;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate txTemplate;
    private final TransactionTemplate requiresNewTemplate;

    public AiModelAdminServiceImpl(AiModelConfigMapper configMapper,
                                   AiModelConfigVersionMapper versionMapper,
                                   AiEmbeddingSpaceMapper spaceMapper,
                                   AiRuntimeControlMapper runtimeControlMapper,
                                   AiIdempotencyRecordMapper idempotencyMapper,
                                   AuditLogService auditLogService,
                                   ManagementScopeGuard managementScopeGuard,
                                   AiCredentialCipher credentialCipher,
                                   AiOutboundPolicy outboundPolicy,
                                   AiConnectivityTester connectivityTester,
                                   DynamicAiModelRegistry registry,
                                   ObjectProvider<EmbeddingSpaceSwitchSupport> switchSupportProvider,
                                   ObjectMapper objectMapper,
                                   PlatformTransactionManager transactionManager) {
        this.configMapper = configMapper;
        this.versionMapper = versionMapper;
        this.spaceMapper = spaceMapper;
        this.runtimeControlMapper = runtimeControlMapper;
        this.idempotencyMapper = idempotencyMapper;
        this.auditLogService = auditLogService;
        this.managementScopeGuard = managementScopeGuard;
        this.credentialCipher = credentialCipher;
        this.outboundPolicy = outboundPolicy;
        this.connectivityTester = connectivityTester;
        this.registry = registry;
        this.switchSupportProvider = switchSupportProvider;
        this.objectMapper = objectMapper;
        this.txTemplate = new TransactionTemplate(transactionManager);
        this.requiresNewTemplate = new TransactionTemplate(transactionManager);
        this.requiresNewTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    // ==================== 查询 ====================

    @Override
    public AiModelConfigListVO listConfigs(LoginUser actor, String modelType,
                                           HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        String filter = null;
        if (modelType != null && !modelType.isBlank()) {
            AiModelType parsed = parseType(modelType);
            if (parsed == null) {
                throw badRequest("modelType 仅支持 CHAT 或 EMBEDDING");
            }
            filter = parsed.name();
        }
        return buildList(filter);
    }

    @Override
    public AiModelConfigDetailVO getConfigDetail(LoginUser actor, Long id,
                                                 HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        requireConfigId(id);
        return loadDetail(id);
    }

    @Override
    public List<AiModelVersionVO> listVersions(LoginUser actor, Long id,
                                               HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        requireConfigId(id);
        AiModelConfig config = configMapper.selectActiveById(id);
        if (config == null) {
            throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CONFIG_NOT_FOUND);
        }
        List<AiModelConfigVersion> versions = versionMapper.selectByConfigId(id);
        List<AiModelVersionVO> result = new ArrayList<>(versions.size());
        for (AiModelConfigVersion version : versions) {
            result.add(toVersionVO(version));
        }
        return result;
    }

    // ==================== 新建配置 ====================

    @Override
    public AiModelConfigDetailVO createConfig(LoginUser actor, CreateAiModelConfigBO bo,
                                              HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        if (bo == null) {
            throw badRequest("请求体不能为空");
        }
        rejectUnknown(bo.hasUnknownFields());
        AiModelType type = parseType(bo.getModelType());
        if (type == null) {
            throw badRequest("modelType 仅支持 CHAT 或 EMBEDDING");
        }
        String name = validateName(bo.getName());
        String remark = normalizeRemark(bo.getRemark());
        ResolvedParams params = resolveParams(type, bo);
        if (params.action() == AiCredentialAction.KEEP) {
            throw badRequest("新建模型配置必须选择 REPLACE 或 CLEAR");
        }
        String normalizedUrl = normalizeAndValidateTarget(params.baseUrl());
        boolean keyless = params.action() == AiCredentialAction.CLEAR;
        if (keyless) {
            requireKeylessAllowed(normalizedUrl);
        }
        return txTemplate.execute(status -> {
            LocalDateTime now = utcNow();
            String actorId = String.valueOf(actor.getUserId());
            AiModelConfig config = new AiModelConfig();
            config.setModelType(type.name());
            config.setName(name);
            config.setRemark(remark);
            config.setVersion(1);
            config.setCreator(actorId);
            config.setCreateTime(now);
            config.setUpdater(actorId);
            config.setUpdateTime(now);
            configMapper.insertConfig(config);
            long configId = config.getId();

            String ciphertext = null;
            String nonce = null;
            String keyVersion = null;
            String mask = null;
            if (!keyless) {
                EncryptedCredential encrypted = encryptCredential(type.name(), configId, 1, params.apiKey());
                ciphertext = encrypted.ciphertext();
                nonce = encrypted.nonce();
                keyVersion = encrypted.keyVersion();
                mask = encrypted.mask();
            }
            AiModelConfigVersion version = buildVersionEntity(type, configId, 1, params, normalizedUrl,
                    ciphertext, nonce, keyVersion, mask, !keyless, actorId, now);
            versionMapper.insertVersion(version);

            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("modelType", type.name());
            detail.put("configId", configId);
            detail.put("versionNo", 1);
            detail.put("credentialAction", params.action().name());
            detail.put("changedFields", "created");
            recordAudit(AuditEventType.AI_MODEL_CONFIG_CREATED, actor, meta, detail);

            return toDetail(buildDetail(config, null, version));
        });
    }

    // ==================== 修改元信息 ====================

    @Override
    public AiModelConfigDetailVO updateMeta(LoginUser actor, Long id, UpdateAiModelConfigMetaBO bo,
                                            HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        requireConfigId(id);
        if (bo == null) {
            throw badRequest("请求体不能为空");
        }
        rejectUnknown(bo.hasUnknownFields());
        int expected = requireExpectedConfigVersion(bo.getExpectedConfigVersion());
        if (!bo.namePresent() && !bo.remarkPresent()) {
            throw badRequest("至少提交 name 或 remark 之一");
        }
        String newName = null;
        if (bo.namePresent()) {
            newName = validateName(bo.getName());
        }
        String newRemark = null;
        if (bo.remarkPresent()) {
            newRemark = normalizeRemark(bo.getRemark());
        }
        final String finalNewName = newName;
        final String finalNewRemark = newRemark;
        final boolean namePresent = bo.namePresent();
        final boolean remarkPresent = bo.remarkPresent();
        return txTemplate.execute(status -> {
            LocalDateTime now = utcNow();
            String actorId = String.valueOf(actor.getUserId());
            AiModelConfig config = configMapper.selectActiveByIdForUpdate(id);
            if (config == null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CONFIG_NOT_FOUND);
            }
            if (!Objects.equals(config.getVersion(), expected)) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            String effectiveName = namePresent ? finalNewName : config.getName();
            String effectiveRemark = remarkPresent ? finalNewRemark : config.getRemark();
            int rows = configMapper.updateMeta(id, expected, effectiveName, effectiveRemark, actorId, now);
            if (rows != 1) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            List<String> changed = new ArrayList<>();
            if (namePresent) {
                changed.add("name");
            }
            if (remarkPresent) {
                changed.add("remark");
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("modelType", config.getModelType());
            detail.put("configId", id);
            detail.put("changedFields", String.join(",", changed));
            recordAudit(AuditEventType.AI_MODEL_CONFIG_UPDATED, actor, meta, detail);

            config.setName(effectiveName);
            config.setRemark(effectiveRemark);
            config.setUpdater(actorId);
            config.setUpdateTime(now);
            config.setVersion(config.getVersion() + 1);
            AiModelConfigVersion active = config.getActiveVersionId() == null
                    ? null : versionMapper.selectVersionById(config.getActiveVersionId());
            AiModelConfigVersion draft = versionMapper.selectDraftByConfigId(id);
            return toDetail(buildDetail(config, active, draft));
        });
    }

    // ==================== 新建版本草稿 ====================

    @Override
    public AiModelConfigDetailVO createVersion(LoginUser actor, Long id, CreateAiModelConfigVersionBO bo,
                                               HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        requireConfigId(id);
        if (bo == null) {
            throw badRequest("请求体不能为空");
        }
        rejectUnknown(bo.hasUnknownFields());
        int expected = requireExpectedConfigVersion(bo.getExpectedConfigVersion());
        return txTemplate.execute(status -> {
            LocalDateTime now = utcNow();
            String actorId = String.valueOf(actor.getUserId());
            AiModelConfig config = configMapper.selectActiveByIdForUpdate(id);
            if (config == null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CONFIG_NOT_FOUND);
            }
            if (!Objects.equals(config.getVersion(), expected)) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            AiModelType type = parseType(config.getModelType());
            if (type == null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CONFIG_NOT_FOUND);
            }
            ResolvedParams params = resolveParams(type, bo);
            String normalizedUrl = normalizeAndValidateTarget(params.baseUrl());
            AiModelConfigVersion latest = versionMapper.selectLatestByConfigId(id);
            int newVersionNo = latest == null ? 1 : latest.getVersionNo() + 1;
            boolean targetChanged = latest != null && !normalizedUrl.equals(latest.getBaseUrl());

            String ciphertext = null;
            String nonce = null;
            String keyVersion = null;
            String mask = null;
            boolean credentialPresent = false;
            switch (params.action()) {
                case REPLACE -> {
                    EncryptedCredential encrypted = encryptCredential(type.name(), id, newVersionNo, params.apiKey());
                    ciphertext = encrypted.ciphertext();
                    nonce = encrypted.nonce();
                    keyVersion = encrypted.keyVersion();
                    mask = encrypted.mask();
                    credentialPresent = true;
                }
                case KEEP -> {
                    if (latest == null) {
                        throw badRequest("没有可沿用的旧凭据");
                    }
                    if (targetChanged) {
                        throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CREDENTIAL_REAUTHORIZATION_REQUIRED);
                    }
                    credentialPresent = Boolean.TRUE.equals(latest.getCredentialPresent());
                    if (credentialPresent) {
                        EncryptedCredential rotated = reencryptCredential(type.name(), id,
                                latest.getVersionNo(), newVersionNo,
                                latest.getCredentialCiphertext(), latest.getCredentialNonce(),
                                latest.getCredentialKeyVersion());
                        ciphertext = rotated.ciphertext();
                        nonce = rotated.nonce();
                        keyVersion = rotated.keyVersion();
                        mask = rotated.mask();
                    } else {
                        requireKeylessAllowed(normalizedUrl);
                    }
                }
                case CLEAR -> {
                    requireKeylessAllowed(normalizedUrl);
                    credentialPresent = false;
                }
            }
            versionMapper.discardDrafts(id, actorId, now);
            AiModelConfigVersion version = buildVersionEntity(type, id, newVersionNo, params, normalizedUrl,
                    ciphertext, nonce, keyVersion, mask, credentialPresent, actorId, now);
            versionMapper.insertVersion(version);
            int bumped = configMapper.bumpVersion(id, expected, actorId, now);
            if (bumped != 1) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            String changedFields = computeChangedFields(latest, version);
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("modelType", type.name());
            detail.put("configId", id);
            detail.put("versionNo", newVersionNo);
            detail.put("credentialAction", params.action().name());
            detail.put("changedFields", changedFields);
            recordAudit(AuditEventType.AI_MODEL_CONFIG_UPDATED, actor, meta, detail);

            config.setUpdater(actorId);
            config.setUpdateTime(now);
            config.setVersion(config.getVersion() + 1);
            AiModelConfigVersion active = config.getActiveVersionId() == null
                    ? null : versionMapper.selectVersionById(config.getActiveVersionId());
            return toDetail(buildDetail(config, active, version));
        });
    }

    // ==================== 连通性测试（幂等） ====================

    @Override
    public AiModelTestResultVO testVersion(LoginUser actor, Long id, Integer versionNo, TestAiModelVersionBO bo,
                                           String idempotencyKey, HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        requireConfigId(id);
        if (versionNo == null || versionNo <= 0) {
            throw badRequest("versionNo 必须为正整数");
        }
        if (bo != null) {
            rejectUnknown(bo.hasUnknownFields());
        }
        if (idempotencyKey == null || !IDEMPOTENCY_KEY_PATTERN.matcher(idempotencyKey).matches()) {
            throw badRequest("缺少或非法的 Idempotency-Key");
        }
        String scopeKey = id + ":" + versionNo;
        String requestHash = sha256Hex(IDEMPOTENCY_OPERATION + '\u001F' + id + '\u001F' + versionNo);
        Long actorUserId = actor.getUserId();
        LocalDateTime now = utcNow();
        LocalDateTime expiresAt = now.plusHours(24);

        PhaseOne phase = txTemplate.execute(status -> {
            // 全局紧急停用优先于幂等重放：停用期间连通性测试一律不可用，不返回历史成功结果
            ensureNotGloballyDisabled();
            AiIdempotencyRecord existing = idempotencyMapper.selectByKey(
                    actorUserId, IDEMPOTENCY_OPERATION, scopeKey, idempotencyKey);
            if (existing != null && existing.getExpiresAt() != null && existing.getExpiresAt().isAfter(now)) {
                if (!requestHash.equals(existing.getRequestHash())) {
                    // 当前接口无可变请求参数，正常客户端不可达；保留为数据库篡改与未来参数扩展的防御校验
                    throw new ServiceException(AiErrorCodeConstants.AI_MODEL_IDEMPOTENCY_CONFLICT);
                }
                if ("COMPLETED".equals(existing.getState())) {
                    return new PhaseOne(true, parseStoredResult(existing.getResponseJson()), null, null);
                }
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_IDEMPOTENCY_IN_PROGRESS);
            }
            AiModelConfig config = configMapper.selectActiveById(id);
            if (config == null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CONFIG_NOT_FOUND);
            }
            AiModelConfigVersion version = versionMapper.selectByConfigAndVersionNo(id, versionNo);
            if (version == null || !Objects.equals(version.getConfigId(), id)
                    || !Objects.equals(version.getModelType(), config.getModelType())) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_NOT_FOUND);
            }
            if (!"DRAFT".equals(version.getStatus())) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT, "仅草稿版本可以测试");
            }
            Long recordId;
            if (existing != null) {
                int reclaimed = "COMPLETED".equals(existing.getState())
                        ? idempotencyMapper.reclaimExpired(existing.getId(), requestHash, now, expiresAt)
                        : idempotencyMapper.reclaimStaleInProgress(existing.getId(), requestHash, now, expiresAt);
                if (reclaimed != 1) {
                    throw new ServiceException(AiErrorCodeConstants.AI_MODEL_IDEMPOTENCY_IN_PROGRESS);
                }
                recordId = existing.getId();
            } else {
                AiIdempotencyRecord record = new AiIdempotencyRecord();
                record.setActorUserId(actorUserId);
                record.setOperation(IDEMPOTENCY_OPERATION);
                record.setScopeKey(scopeKey);
                record.setIdemKey(idempotencyKey);
                record.setRequestHash(requestHash);
                record.setCreatedAt(now);
                record.setUpdatedAt(now);
                record.setExpiresAt(expiresAt);
                try {
                    idempotencyMapper.insertRecord(record);
                } catch (DuplicateKeyException ex) {
                    throw new ServiceException(AiErrorCodeConstants.AI_MODEL_IDEMPOTENCY_IN_PROGRESS);
                }
                recordId = record.getId();
            }
            return new PhaseOne(false, null, version, recordId);
        });
        if (phase.replay()) {
            return phase.replayResult();
        }
        AiConnectivityTester.ProbeResult probe = connectivityTester.probe(phase.version());
        Long recordId = phase.idempotencyRecordId();
        try {
            return txTemplate.execute(status -> completeTest(actor, meta, phase.version(), probe, recordId));
        } catch (RuntimeException ex) {
            cleanupIdempotencyRecord(recordId);
            throw ex;
        }
    }

    private AiModelTestResultVO completeTest(LoginUser actor,
                                             HttpRequestMeta meta,
                                             AiModelConfigVersion version,
                                             AiConnectivityTester.ProbeResult probe,
                                             Long recordId) {
        LocalDateTime now = utcNow();
        String actorId = String.valueOf(actor.getUserId());
        String testStatus = probe.success() ? "PASSED" : "FAILED";
        String failureCategory = probe.success() ? null
                : (probe.failureCategory() == null ? AiFailureCategory.UNKNOWN.name() : probe.failureCategory().name());
        Integer observedDimensions = probe.success() ? probe.observedDimensions() : null;
        String observedModel = probe.success() ? probe.observedModel() : null;
        int durationMs = (int) Math.min(Integer.MAX_VALUE, Math.max(0L, probe.durationMs()));
        int updated = versionMapper.updateTestResult(version.getId(), testStatus, now, durationMs,
                observedDimensions, observedModel, failureCategory, actorId, now);
        if (updated != 1) {
            throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT, "版本已变更，测试结果未写入");
        }
        AiModelTestResultVO result = AiModelTestResultVO.builder()
                .configId(String.valueOf(version.getConfigId()))
                .versionNo(version.getVersionNo())
                .testStatus(testStatus)
                .failureCategory(failureCategory)
                .durationMs(probe.durationMs())
                .observedModel(observedModel)
                .observedDimensions(observedDimensions)
                .retryCount(probe.retryCount())
                .httpStatus(probe.httpStatus())
                .traceId(probe.traceId())
                .build();
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("modelType", version.getModelType());
        detail.put("configId", version.getConfigId());
        detail.put("versionNo", version.getVersionNo());
        detail.put("testOutcome", testStatus);
        if (failureCategory != null) {
            detail.put("failureCategory", failureCategory);
        }
        recordAudit(AuditEventType.AI_MODEL_VERSION_TESTED, actor, meta, detail);
        String json = objectMapper.writeValueAsString(result);
        int completed = idempotencyMapper.complete(recordId, GlobalErrorCodeConstants.SUCCESS.code(), json, now);
        if (completed != 1) {
            throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT);
        }
        return result;
    }

    private void cleanupIdempotencyRecord(Long recordId) {
        if (recordId == null) {
            return;
        }
        try {
            requiresNewTemplate.executeWithoutResult(status -> idempotencyMapper.deleteInProgress(recordId));
        } catch (Exception ex) {
            log.warn("[ai][idempotency cleanup failed err={}]", ex.getClass().getSimpleName());
        }
    }

    private AiModelTestResultVO parseStoredResult(String json) {
        if (json == null || json.isBlank()) {
            throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT);
        }
        try {
            AiModelTestResultVO vo = objectMapper.readValue(json, AiModelTestResultVO.class);
            if (vo == null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT);
            }
            return vo;
        } catch (ServiceException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT);
        }
    }

    // ==================== 启用版本 ====================

    @Override
    public AiModelConfigDetailVO activateVersion(LoginUser actor, Long id, Integer versionNo,
                                                 ActivateAiModelVersionBO bo, HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        requireConfigId(id);
        if (versionNo == null || versionNo <= 0) {
            throw badRequest("versionNo 必须为正整数");
        }
        if (bo == null) {
            throw badRequest("请求体不能为空");
        }
        rejectUnknown(bo.hasUnknownFields());
        int expected = requireExpectedConfigVersion(bo.getExpectedConfigVersion());
        if (!Boolean.TRUE.equals(bo.getConfirmed())) {
            throw badRequest("启用模型版本必须显式确认");
        }
        boolean confirmSpaceChange = Boolean.TRUE.equals(bo.getConfirmSpaceChange());
        ActivationExecution execution = txTemplate.execute(status -> {
            LocalDateTime now = utcNow();
            String actorId = String.valueOf(actor.getUserId());
            AiModelConfig snapshot = configMapper.selectActiveById(id);
            if (snapshot == null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CONFIG_NOT_FOUND);
            }
            AiModelType type = parseType(snapshot.getModelType());
            if (type == null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CONFIG_NOT_FOUND);
            }
            // 锁定同类型全部配置，串行化跨配置切换
            List<AiModelConfig> lockedConfigs = configMapper.selectActiveByModelTypeForUpdate(type.name());
            AiModelConfig targetConfig = null;
            for (AiModelConfig candidate : lockedConfigs) {
                if (Objects.equals(candidate.getId(), id)) {
                    targetConfig = candidate;
                    break;
                }
            }
            if (targetConfig == null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CONFIG_NOT_FOUND);
            }
            if (!Objects.equals(targetConfig.getVersion(), expected)) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            AiModelConfigVersion target = versionMapper.selectByConfigAndVersionNo(id, versionNo);
            if (target == null || !Objects.equals(target.getConfigId(), id)
                    || !Objects.equals(target.getModelType(), type.name())) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_NOT_FOUND);
            }
            if (!"DRAFT".equals(target.getStatus())) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT, "仅草稿版本可以启用");
            }
            AiModelConfigVersion latest = versionMapper.selectLatestByConfigId(id);
            if (latest != null && !Objects.equals(latest.getVersionNo(), target.getVersionNo())) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT, "仅最新草稿版本可以启用");
            }
            if (!"PASSED".equals(target.getTestStatus())) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_TEST_NOT_PASSED);
            }
            AiModelConfigVersion oldActive = versionMapper.selectActiveByModelType(type.name());
            Long spaceIdToSet = null;
            Long previousSpaceId = null;
            boolean spaceSwitched = false;
            if (type == AiModelType.EMBEDDING) {
                // 启用前复核存量配置，避免历史/外部写入的越界参数进入 E06 索引后才发现不受支持。
                validateEmbeddingParameters(target.getDimensions(), target.getMaxInputLength());
                String observedRevision = target.getObservedModel();
                if (observedRevision == null || observedRevision.isBlank()
                        || target.getDimensions() == null || target.getInputProcessingVersion() == null) {
                    throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT);
                }
                String newSpaceKey = AiSpaceKey.compute(target.getProvider(), target.getModelName(),
                        observedRevision, target.getDimensions(), target.getInputProcessingVersion());
                AiEmbeddingSpace oldSpace = null;
                if (oldActive != null) {
                    if (oldActive.getEmbeddingSpaceId() == null) {
                        throw new ServiceException(AiErrorCodeConstants.AI_EMBEDDING_SPACE_UNAVAILABLE);
                    }
                    oldSpace = spaceMapper.selectSpaceById(oldActive.getEmbeddingSpaceId());
                    if (oldSpace == null) {
                        throw new ServiceException(AiErrorCodeConstants.AI_EMBEDDING_SPACE_UNAVAILABLE);
                    }
                }
                boolean semanticSwitch = oldSpace != null && !oldSpace.getSpaceKey().equals(newSpaceKey);
                EmbeddingSpaceSwitchSupport support = switchSupportProvider.getIfAvailable();
                if (semanticSwitch) {
                    if (support == null) {
                        throw new ServiceException(AiErrorCodeConstants.AI_EMBEDDING_SPACE_SWITCH_UNSUPPORTED);
                    }
                    if (!confirmSpaceChange) {
                        throw new ServiceException(AiErrorCodeConstants.AI_EMBEDDING_SPACE_SWITCH_CONFIRM_REQUIRED);
                    }
                }
                AiEmbeddingSpace newSpace = spaceMapper.selectBySpaceKey(newSpaceKey);
                if (newSpace == null) {
                    AiEmbeddingSpace created = new AiEmbeddingSpace();
                    created.setSpaceKey(newSpaceKey);
                    created.setProvider(target.getProvider());
                    created.setModelName(target.getModelName());
                    created.setObservedModelRevision(observedRevision);
                    created.setDimensions(target.getDimensions());
                    created.setInputProcessingVersion(target.getInputProcessingVersion());
                    created.setCreatedFromVersionId(target.getId());
                    created.setCreatedAt(now);
                    spaceMapper.insertSpace(created);
                    newSpace = created;
                } else if (newSpace.getRetiredAt() != null) {
                    spaceMapper.reactivate(newSpace.getId());
                    newSpace.setRetiredAt(null);
                }
                if (semanticSwitch) {
                    EmbeddingSpaceSwitchContext context = new EmbeddingSpaceSwitchContext(
                            id, versionNo, actor.getUserId(),
                            oldSpace.getId(), oldSpace.getSpaceKey(),
                            newSpace.getId(), newSpaceKey,
                            target.getProvider(), target.getModelName(), observedRevision,
                            target.getDimensions(), target.getInputProcessingVersion());
                    support.prepareSwitch(context);
                    spaceMapper.retire(oldSpace.getId(), now);
                    previousSpaceId = oldSpace.getId();
                    spaceSwitched = true;
                }
                spaceIdToSet = newSpace.getId();
            }
            if (oldActive != null) {
                int superseded = versionMapper.markSuperseded(oldActive.getId(), actorId, now);
                if (superseded != 1) {
                    throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT);
                }
            }
            if (oldActive != null && oldActive.getConfigId() != null && !Objects.equals(oldActive.getConfigId(), id)) {
                // 先释放旧配置的生效指针，满足每类型至多一个生效配置的唯一索引，再写入新指针
                int cleared = configMapper.clearActiveVersionUnconditional(oldActive.getConfigId(), oldActive.getId(), actorId, now);
                if (cleared != 1) {
                    throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
                }
            }
            int activated = versionMapper.markActive(target.getId(), spaceIdToSet, actorId, now);
            if (activated != 1) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT);
            }
            int pointerUpdated = configMapper.updateActiveVersion(id, expected, target.getId(), actorId, now);
            if (pointerUpdated != 1) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("modelType", type.name());
            detail.put("configId", id);
            detail.put("versionNo", versionNo);
            detail.put("changedFields", spaceIdToSet == null ? "activeVersionId" : "activeVersionId,embeddingSpaceId");
            if (spaceIdToSet != null) {
                detail.put("spaceId", spaceIdToSet);
            }
            if (previousSpaceId != null) {
                detail.put("previousSpaceId", previousSpaceId);
            }
            recordAudit(AuditEventType.AI_MODEL_ACTIVATED, actor, meta, detail);
            return new ActivationExecution(type, oldActive == null ? null : oldActive.getId(), target.getId(), spaceSwitched);
        });
        try {
            registry.onActivated(execution.modelType(), execution.oldVersionId(), execution.newVersionId(), execution.spaceSwitched());
        } catch (RuntimeException ex) {
            log.warn("[ai][registry switch failed err={}]", ex.getClass().getSimpleName());
        }
        return loadDetail(id);
    }

    // ==================== 删除配置 ====================

    @Override
    public void deleteConfig(LoginUser actor, Long id, Integer expectedConfigVersion,
                             HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        requireConfigId(id);
        int expected = requireExpectedConfigVersion(expectedConfigVersion);
        txTemplate.executeWithoutResult(status -> {
            LocalDateTime now = utcNow();
            String actorId = String.valueOf(actor.getUserId());
            AiModelConfig config = configMapper.selectActiveByIdForUpdate(id);
            if (config == null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CONFIG_NOT_FOUND);
            }
            if (!Objects.equals(config.getVersion(), expected)) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            if (config.getActiveVersionId() != null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT, "生效中的模型配置不能删除");
            }
            versionMapper.discardDrafts(id, actorId, now);
            int deleted = configMapper.softDelete(id, expected, actorId, now);
            if (deleted != 1) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("modelType", config.getModelType());
            detail.put("configId", id);
            detail.put("changedFields", "deleted");
            recordAudit(AuditEventType.AI_MODEL_CONFIG_DELETED, actor, meta, detail);
        });
    }

    // ==================== 单模型紧急停用 ====================

    @Override
    public AiModelConfigDetailVO disableConfig(LoginUser actor, Long id, DisableAiModelConfigBO bo,
                                               HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        requireConfigId(id);
        if (bo == null) {
            throw badRequest("请求体不能为空");
        }
        rejectUnknown(bo.hasUnknownFields());
        int expected = requireExpectedConfigVersion(bo.getExpectedConfigVersion());
        txTemplate.executeWithoutResult(status -> {
            LocalDateTime now = utcNow();
            String actorId = String.valueOf(actor.getUserId());
            AiModelConfig config = configMapper.selectActiveByIdForUpdate(id);
            if (config == null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CONFIG_NOT_FOUND);
            }
            if (!Objects.equals(config.getVersion(), expected)) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            if (config.getActiveVersionId() == null) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT, "当前模型没有生效版本");
            }
            AiModelConfigVersion active = versionMapper.selectVersionById(config.getActiveVersionId());
            if (active == null || !"ACTIVE".equals(active.getStatus())) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT);
            }
            int superseded = versionMapper.markSuperseded(active.getId(), actorId, now);
            if (superseded != 1) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT);
            }
            int cleared = configMapper.clearActiveVersion(id, expected, active.getId(), actorId, now);
            if (cleared != 1) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("modelType", config.getModelType());
            detail.put("configId", id);
            detail.put("versionNo", active.getVersionNo());
            detail.put("changedFields", "activeVersionId");
            enqueueOutbox(AuditEventType.AI_MODEL_DISABLED, actor, meta, detail);
        });
        try {
            registry.revokeConfig(id);
        } catch (RuntimeException ex) {
            log.warn("[ai][registry revoke failed err={}]", ex.getClass().getSimpleName());
        }
        return loadDetail(id);
    }

    // ==================== 全局紧急停用 / 恢复 ====================

    @Override
    public AiModelConfigListVO emergencyDisable(LoginUser actor, EmergencyDisableBO bo,
                                                HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        if (bo != null) {
            rejectUnknown(bo.hasUnknownFields());
        }
        txTemplate.executeWithoutResult(status -> {
            LocalDateTime now = utcNow();
            String actorId = String.valueOf(actor.getUserId());
            AiRuntimeControl control = runtimeControlMapper.selectControlForUpdate();
            if (control == null) {
                throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "模型运行控制状态不可用");
            }
            if (Boolean.TRUE.equals(control.getGlobalDisabled())) {
                return;
            }
            int rows = runtimeControlMapper.enableGlobalDisable(actor.getUserId(), now);
            if (rows != 1) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("globalDisabled", true);
            detail.put("changedFields", "globalDisabled");
            enqueueOutbox(AuditEventType.AI_MODEL_EMERGENCY_DISABLED, actor, meta, detail);
        });
        try {
            registry.revokeAll();
        } catch (RuntimeException ex) {
            log.warn("[ai][registry revokeAll failed err={}]", ex.getClass().getSimpleName());
        }
        return buildList(null);
    }

    @Override
    public AiModelConfigListVO emergencyRestore(LoginUser actor, EmergencyRestoreBO bo,
                                                HttpRequestMeta meta, String requestPath) {
        guard(actor, meta, requestPath);
        if (bo == null) {
            throw badRequest("请求体不能为空");
        }
        rejectUnknown(bo.hasUnknownFields());
        int expected = requireExpectedGlobalVersion(bo.getExpectedGlobalVersion());
        if (!Boolean.TRUE.equals(bo.getConfirmed())) {
            throw badRequest("恢复全局模型能力必须显式确认");
        }
        txTemplate.executeWithoutResult(status -> {
            LocalDateTime now = utcNow();
            AiRuntimeControl control = runtimeControlMapper.selectControlForUpdate();
            if (control == null) {
                throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "模型运行控制状态不可用");
            }
            if (!Boolean.TRUE.equals(control.getGlobalDisabled())) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_STATE_CONFLICT, "当前未处于全局停用状态");
            }
            if (!Objects.equals(control.getVersion(), expected)) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            int rows = runtimeControlMapper.restoreGlobal(expected, now);
            if (rows != 1) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_VERSION_CONFLICT);
            }
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("globalDisabled", false);
            detail.put("changedFields", "globalDisabled");
            recordAudit(AuditEventType.AI_MODEL_EMERGENCY_RESTORED, actor, meta, detail);
        });
        return buildList(null);
    }

    // ==================== 参数解析与校验 ====================

    private ResolvedParams resolveParams(AiModelType type, AiModelVersionFieldsBO bo) {
        String rawAction = bo.getCredentialAction();
        if (rawAction == null || rawAction.isBlank()) {
            throw badRequest("credentialAction 不能为空");
        }
        AiCredentialAction action;
        try {
            action = AiCredentialAction.valueOf(rawAction.strip());
        } catch (IllegalArgumentException ex) {
            throw badRequest("credentialAction 仅支持 KEEP、REPLACE 或 CLEAR");
        }
        String provider = bo.getProvider() == null || bo.getProvider().isBlank()
                ? "OPENAI_COMPATIBLE" : bo.getProvider().strip();
        if (!"OPENAI_COMPATIBLE".equals(provider)) {
            throw badRequest("provider 仅支持 OPENAI_COMPATIBLE");
        }
        if (bo.getBaseUrl() == null || bo.getBaseUrl().isBlank()) {
            throw badRequest("baseUrl 不能为空");
        }
        String rawBaseUrl = bo.getBaseUrl().strip();
        String modelName = validateModelName(bo.getModelName());

        int timeoutMs = bo.getTimeoutMs() == null
                ? (type == AiModelType.CHAT ? 60_000 : 30_000) : bo.getTimeoutMs();
        int minTimeout = 5_000;
        int maxTimeout = type == AiModelType.CHAT ? 180_000 : 120_000;
        if (timeoutMs < minTimeout || timeoutMs > maxTimeout) {
            throw badRequest("timeoutMs 超出允许范围");
        }
        int maxRetries = bo.getMaxRetries() == null
                ? (type == AiModelType.CHAT ? 1 : 2) : bo.getMaxRetries();
        if (maxRetries < 0 || maxRetries > 3) {
            throw badRequest("maxRetries 需在 0 到 3 之间");
        }

        Double temperature = null;
        Integer maxOutputTokens = null;
        Integer contextWindow = null;
        Boolean streamEnabled = null;
        String reasoningCompat = null;
        Integer dimensions = null;
        Integer maxInputLength = null;
        Integer maxBatchSize = null;
        Boolean outputDimensionsEnabled = null;
        String inputProcessingVersion = null;

        if (type == AiModelType.CHAT) {
            if (bo.dimensionsPresent() || bo.maxInputLengthPresent() || bo.maxBatchSizePresent()
                    || bo.outputDimensionsEnabledPresent() || bo.inputProcessingVersionPresent()) {
                throw badRequest("对话模型不允许提交向量化专用字段");
            }
            temperature = bo.temperaturePresent() && bo.getTemperature() != null ? bo.getTemperature() : 0.2d;
            if (!Double.isFinite(temperature) || temperature < 0d || temperature > 2d) {
                throw badRequest("temperature 需在 0 到 2 之间");
            }
            maxOutputTokens = bo.maxOutputTokensPresent() && bo.getMaxOutputTokens() != null
                    ? bo.getMaxOutputTokens() : 2048;
            if (maxOutputTokens < 1 || maxOutputTokens > 32_768) {
                throw badRequest("maxOutputTokens 需在 1 到 32768 之间");
            }
            contextWindow = bo.getContextWindow();
            if (contextWindow == null || contextWindow < 128 || contextWindow > 10_000_000) {
                throw badRequest("contextWindow 必填且需在 128 到 10000000 之间");
            }
            streamEnabled = bo.streamEnabledPresent() && bo.getStreamEnabled() != null
                    ? bo.getStreamEnabled() : Boolean.FALSE;
            reasoningCompat = bo.reasoningCompatPresent() && bo.getReasoningCompat() != null
                    ? bo.getReasoningCompat().strip() : AiReasoningCompat.NONE.name();
            if (!AiReasoningCompat.NONE.name().equals(reasoningCompat)
                    && !AiReasoningCompat.REASONING_CONTENT.name().equals(reasoningCompat)) {
                throw badRequest("reasoningCompat 仅支持 NONE 或 REASONING_CONTENT");
            }
        } else {
            if (bo.temperaturePresent() || bo.maxOutputTokensPresent() || bo.contextWindowPresent()
                    || bo.streamEnabledPresent() || bo.reasoningCompatPresent()) {
                throw badRequest("向量化模型不允许提交对话专用字段");
            }
            dimensions = bo.getDimensions();
            maxInputLength = bo.getMaxInputLength();
            validateEmbeddingParameters(dimensions, maxInputLength);
            maxBatchSize = bo.maxBatchSizePresent() && bo.getMaxBatchSize() != null
                    ? bo.getMaxBatchSize() : 16;
            if (maxBatchSize < 1 || maxBatchSize > 2048) {
                throw badRequest("maxBatchSize 需在 1 到 2048 之间");
            }
            outputDimensionsEnabled = bo.outputDimensionsEnabledPresent() && bo.getOutputDimensionsEnabled() != null
                    ? bo.getOutputDimensionsEnabled() : Boolean.FALSE;
            inputProcessingVersion = bo.inputProcessingVersionPresent() && bo.getInputProcessingVersion() != null
                    ? bo.getInputProcessingVersion().strip() : "v1";
            if (!INPUT_VERSION_PATTERN.matcher(inputProcessingVersion).matches()) {
                throw badRequest("inputProcessingVersion 需为 1 到 32 位字母、数字、点、下划线或连字符");
            }
        }

        String apiKey = null;
        if (action == AiCredentialAction.REPLACE) {
            if (!bo.apiKeyPresent() || bo.getApiKey() == null || bo.getApiKey().strip().isEmpty()) {
                throw badRequest("credentialAction=REPLACE 必须提供 apiKey");
            }
            apiKey = bo.getApiKey().strip();
            if (apiKey.length() > 4096) {
                throw badRequest("apiKey 长度不能超过 4096");
            }
        } else if (bo.apiKeyPresent()) {
            throw badRequest("仅 credentialAction=REPLACE 允许提交 apiKey");
        }

        return new ResolvedParams(provider, rawBaseUrl, modelName, action, apiKey, timeoutMs, maxRetries,
                temperature, maxOutputTokens, contextWindow, streamEnabled, reasoningCompat,
                dimensions, maxInputLength, maxBatchSize, outputDimensionsEnabled, inputProcessingVersion);
    }

    /**
     * 向量模型参数需同时满足 E02 连通性测试与 E06 索引/向量存储（V027：128–4096 维，分块档位要求 maxInputLength ≥ 200）。
     */
    static void validateEmbeddingParameters(Integer dimensions, Integer maxInputLength) {
        if (dimensions == null || dimensions < MIN_EMBEDDING_DIMENSIONS || dimensions > MAX_EMBEDDING_DIMENSIONS) {
            throw badRequest("dimensions 必填且需在 " + MIN_EMBEDDING_DIMENSIONS
                    + " 到 " + MAX_EMBEDDING_DIMENSIONS + " 之间");
        }
        if (maxInputLength == null || maxInputLength < MIN_EMBEDDING_MAX_INPUT_LENGTH
                || maxInputLength > MAX_EMBEDDING_MAX_INPUT_LENGTH) {
            throw badRequest("maxInputLength 必填且需在 " + MIN_EMBEDDING_MAX_INPUT_LENGTH
                    + " 到 " + MAX_EMBEDDING_MAX_INPUT_LENGTH + " 之间");
        }
    }

    private String validateModelName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw badRequest("modelName 不能为空");
        }
        String modelName = raw.strip();
        if (modelName.length() > 128) {
            throw badRequest("modelName 不能超过 128 个字符");
        }
        if (modelName.startsWith("/") || modelName.endsWith("/") || modelName.contains("//")
                || modelName.contains("..")) {
            throw badRequest("modelName 格式不正确");
        }
        for (int i = 0; i < modelName.length(); i++) {
            char c = modelName.charAt(i);
            boolean allowed = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')
                    || c == '.' || c == '_' || c == ':' || c == '/' || c == '-';
            if (!allowed) {
                throw badRequest("modelName 包含不允许的字符");
            }
        }
        return modelName;
    }

    private String validateName(String raw) {
        if (raw == null || raw.isBlank()) {
            throw badRequest("name 不能为空");
        }
        String name = raw.strip();
        if (name.length() > 50) {
            throw badRequest("name 不能超过 50 个字符");
        }
        return name;
    }

    private String normalizeRemark(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > 500) {
            throw badRequest("remark 不能超过 500 个字符");
        }
        return trimmed;
    }

    private void requireCipherConfigured() {
        if (!credentialCipher.isConfigured()) {
            throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CREDENTIAL_UNAVAILABLE);
        }
    }

    private EncryptedCredential encryptCredential(String modelType, long configId, int versionNo, String apiKey) {
        requireCipherConfigured();
        try {
            return credentialCipher.encrypt(modelType, configId, versionNo, apiKey);
        } catch (AiCredentialUnavailableException ex) {
            throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CREDENTIAL_UNAVAILABLE);
        }
    }

    private EncryptedCredential reencryptCredential(String modelType, long configId,
                                                    int fromVersionNo, int toVersionNo,
                                                    String ciphertext, String nonce, String keyVersion) {
        requireCipherConfigured();
        try {
            return credentialCipher.reencrypt(modelType, configId, fromVersionNo, toVersionNo,
                    ciphertext, nonce, keyVersion);
        } catch (AiCredentialUnavailableException ex) {
            throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CREDENTIAL_UNAVAILABLE);
        }
    }

    private String normalizeAndValidateTarget(String rawBaseUrl) {
        try {
            return outboundPolicy.validateForSave(rawBaseUrl);
        } catch (AiTargetRejectedException ex) {
            switch (ex.getReason()) {
                case INVALID_URL -> throw badRequest("模型服务地址格式不正确");
                case KEYLESS_NOT_ALLOWED -> throw new ServiceException(AiErrorCodeConstants.AI_MODEL_KEYLESS_TARGET_NOT_ALLOWED);
                case NOT_APPROVED, FORBIDDEN_ADDRESS -> throw new ServiceException(AiErrorCodeConstants.AI_MODEL_TARGET_NOT_APPROVED);
                default -> throw new ServiceException(AiErrorCodeConstants.AI_MODEL_TARGET_NOT_APPROVED);
            }
        }
    }

    private void requireKeylessAllowed(String normalizedUrl) {
        try {
            outboundPolicy.validateKeylessAllowed(normalizedUrl);
        } catch (AiTargetRejectedException ex) {
            if (ex.getReason() == AiTargetRejectedException.Reason.NOT_APPROVED) {
                throw new ServiceException(AiErrorCodeConstants.AI_MODEL_TARGET_NOT_APPROVED);
            }
            throw new ServiceException(AiErrorCodeConstants.AI_MODEL_KEYLESS_TARGET_NOT_ALLOWED);
        }
    }

    private void ensureNotGloballyDisabled() {
        AiRuntimeControl control = runtimeControlMapper.selectControl();
        if (control == null) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "模型运行控制状态不可用");
        }
        if (Boolean.TRUE.equals(control.getGlobalDisabled())) {
            throw new ServiceException(AiErrorCodeConstants.AI_MODEL_UNAVAILABLE);
        }
    }

    private int requireExpectedConfigVersion(Integer value) {
        if (value == null || value < 1) {
            throw badRequest("expectedConfigVersion 必填且必须为正整数");
        }
        return value;
    }

    private int requireExpectedGlobalVersion(Integer value) {
        if (value == null || value < 1) {
            throw badRequest("expectedGlobalVersion 必填且必须为正整数");
        }
        return value;
    }

    private static void requireConfigId(Long id) {
        if (id == null || id <= 0) {
            throw badRequest("模型配置 ID 不合法");
        }
    }

    private static void rejectUnknown(boolean hasUnknown) {
        if (hasUnknown) {
            throw badRequest("请求包含未允许的字段");
        }
    }

    private static AiModelType parseType(String code) {
        if (code == null) {
            return null;
        }
        return switch (code.strip()) {
            case "CHAT" -> AiModelType.CHAT;
            case "EMBEDDING" -> AiModelType.EMBEDDING;
            default -> null;
        };
    }

    private static ServiceException badRequest(String message) {
        return new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, message);
    }

    // ==================== 实体构建与映射 ====================

    private AiModelConfigVersion buildVersionEntity(AiModelType type, long configId, int versionNo,
                                                    ResolvedParams params, String normalizedUrl,
                                                    String ciphertext, String nonce, String keyVersion, String mask,
                                                    boolean credentialPresent, String actorId, LocalDateTime now) {
        AiModelConfigVersion version = new AiModelConfigVersion();
        version.setConfigId(configId);
        version.setModelType(type.name());
        version.setVersionNo(versionNo);
        version.setStatus("DRAFT");
        version.setProvider(params.provider());
        version.setBaseUrl(normalizedUrl);
        version.setModelName(params.modelName());
        version.setCredentialCiphertext(credentialPresent ? ciphertext : null);
        version.setCredentialNonce(credentialPresent ? nonce : null);
        version.setCredentialKeyVersion(credentialPresent ? keyVersion : null);
        version.setCredentialMask(credentialPresent ? mask : null);
        version.setCredentialPresent(credentialPresent);
        version.setTimeoutMs(params.timeoutMs());
        version.setMaxRetries(params.maxRetries());
        if (type == AiModelType.CHAT) {
            version.setTemperature(params.temperature());
            version.setMaxOutputTokens(params.maxOutputTokens());
            version.setContextWindow(params.contextWindow());
            version.setStreamEnabled(params.streamEnabled());
            version.setReasoningCompat(params.reasoningCompat());
        } else {
            version.setDimensions(params.dimensions());
            version.setMaxInputLength(params.maxInputLength());
            version.setMaxBatchSize(params.maxBatchSize());
            version.setOutputDimensionsEnabled(params.outputDimensionsEnabled());
            version.setInputProcessingVersion(params.inputProcessingVersion());
        }
        version.setTestStatus("NOT_TESTED");
        version.setCreator(actorId);
        version.setCreateTime(now);
        version.setUpdater(actorId);
        version.setUpdateTime(now);
        return version;
    }

    private String computeChangedFields(AiModelConfigVersion prev, AiModelConfigVersion next) {
        if (prev == null) {
            return "created";
        }
        List<String> changed = new ArrayList<>();
        diff(changed, "baseUrl", prev.getBaseUrl(), next.getBaseUrl());
        diff(changed, "modelName", prev.getModelName(), next.getModelName());
        diff(changed, "timeoutMs", prev.getTimeoutMs(), next.getTimeoutMs());
        diff(changed, "maxRetries", prev.getMaxRetries(), next.getMaxRetries());
        diff(changed, "temperature", prev.getTemperature(), next.getTemperature());
        diff(changed, "maxOutputTokens", prev.getMaxOutputTokens(), next.getMaxOutputTokens());
        diff(changed, "contextWindow", prev.getContextWindow(), next.getContextWindow());
        diff(changed, "streamEnabled", prev.getStreamEnabled(), next.getStreamEnabled());
        diff(changed, "reasoningCompat", prev.getReasoningCompat(), next.getReasoningCompat());
        diff(changed, "dimensions", prev.getDimensions(), next.getDimensions());
        diff(changed, "maxInputLength", prev.getMaxInputLength(), next.getMaxInputLength());
        diff(changed, "maxBatchSize", prev.getMaxBatchSize(), next.getMaxBatchSize());
        diff(changed, "outputDimensionsEnabled", prev.getOutputDimensionsEnabled(), next.getOutputDimensionsEnabled());
        diff(changed, "inputProcessingVersion", prev.getInputProcessingVersion(), next.getInputProcessingVersion());
        if (!Objects.equals(prev.getCredentialPresent(), next.getCredentialPresent())
                || !Objects.equals(prev.getCredentialCiphertext(), next.getCredentialCiphertext())
                || !Objects.equals(prev.getCredentialKeyVersion(), next.getCredentialKeyVersion())) {
            changed.add("credential");
        }
        if (changed.isEmpty()) {
            changed.add("version");
        }
        return String.join(",", changed);
    }

    private static void diff(List<String> changed, String name, Object prev, Object next) {
        if (!Objects.equals(prev, next)) {
            changed.add(name);
        }
    }

    private AiModelConfigDetailVO loadDetail(Long id) {
        AiModelConfig config = configMapper.selectActiveById(id);
        if (config == null) {
            throw new ServiceException(AiErrorCodeConstants.AI_MODEL_CONFIG_NOT_FOUND);
        }
        AiModelConfigVersion active = config.getActiveVersionId() == null
                ? null : versionMapper.selectVersionById(config.getActiveVersionId());
        AiModelConfigVersion draft = versionMapper.selectDraftByConfigId(id);
        return toDetail(buildDetail(config, active, draft));
    }

    private AiModelConfigSummaryVO buildDetail(AiModelConfig config,
                                               AiModelConfigVersion active,
                                               AiModelConfigVersion draft) {
        return AiModelConfigSummaryVO.builder()
                .id(String.valueOf(config.getId()))
                .modelType(config.getModelType())
                .name(config.getName())
                .remark(config.getRemark())
                .activeVersionId(config.getActiveVersionId() == null ? null : String.valueOf(config.getActiveVersionId()))
                .version(config.getVersion())
                .createTime(cn.learnloop.system.system.service.UtcTimeUtils.formatUtc(config.getCreateTime()))
                .updateTime(cn.learnloop.system.system.service.UtcTimeUtils.formatUtc(config.getUpdateTime()))
                .activeVersion(toVersionVO(active))
                .draftVersion(toVersionVO(draft))
                .build();
    }

    private static AiModelConfigDetailVO toDetail(AiModelConfigSummaryVO summary) {
        AiModelConfigDetailVO detail = new AiModelConfigDetailVO();
        detail.setId(summary.getId());
        detail.setModelType(summary.getModelType());
        detail.setName(summary.getName());
        detail.setRemark(summary.getRemark());
        detail.setActiveVersionId(summary.getActiveVersionId());
        detail.setVersion(summary.getVersion());
        detail.setCreateTime(summary.getCreateTime());
        detail.setUpdateTime(summary.getUpdateTime());
        detail.setActiveVersion(summary.getActiveVersion());
        detail.setDraftVersion(summary.getDraftVersion());
        return detail;
    }

    private AiModelVersionVO toVersionVO(AiModelConfigVersion version) {
        if (version == null) {
            return null;
        }
        boolean present = Boolean.TRUE.equals(version.getCredentialPresent());
        return AiModelVersionVO.builder()
                .id(String.valueOf(version.getId()))
                .versionNo(version.getVersionNo())
                .status(version.getStatus())
                .provider(version.getProvider())
                .baseUrl(version.getBaseUrl())
                .modelName(version.getModelName())
                .credentialPresent(present)
                .credentialMask(present ? version.getCredentialMask() : null)
                .timeoutMs(version.getTimeoutMs())
                .maxRetries(version.getMaxRetries())
                .temperature(version.getTemperature())
                .maxOutputTokens(version.getMaxOutputTokens())
                .contextWindow(version.getContextWindow())
                .streamEnabled(version.getStreamEnabled())
                .reasoningCompat(version.getReasoningCompat())
                .dimensions(version.getDimensions())
                .maxInputLength(version.getMaxInputLength())
                .maxBatchSize(version.getMaxBatchSize())
                .outputDimensionsEnabled(version.getOutputDimensionsEnabled())
                .inputProcessingVersion(version.getInputProcessingVersion())
                .embeddingSpaceId(version.getEmbeddingSpaceId() == null ? null : String.valueOf(version.getEmbeddingSpaceId()))
                .testStatus(version.getTestStatus())
                .testedAt(cn.learnloop.system.system.service.UtcTimeUtils.formatUtc(version.getTestedAt()))
                .testDurationMs(version.getTestDurationMs())
                .observedDimensions(version.getObservedDimensions())
                .observedModel(version.getObservedModel())
                .testFailureCategory(version.getTestFailureCategory())
                .creator(version.getCreator())
                .createTime(cn.learnloop.system.system.service.UtcTimeUtils.formatUtc(version.getCreateTime()))
                .updater(version.getUpdater())
                .updateTime(cn.learnloop.system.system.service.UtcTimeUtils.formatUtc(version.getUpdateTime()))
                .build();
    }

    private AiModelConfigListVO buildList(String modelTypeFilter) {
        AiRuntimeControl control = runtimeControlMapper.selectControl();
        if (control == null) {
            throw new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE, "模型运行控制状态不可用");
        }
        List<AiModelConfig> configs = configMapper.selectActiveList(modelTypeFilter);
        List<AiModelConfigSummaryVO> items = new ArrayList<>(configs.size());
        for (AiModelConfig config : configs) {
            AiModelConfigVersion active = config.getActiveVersionId() == null
                    ? null : versionMapper.selectVersionById(config.getActiveVersionId());
            AiModelConfigVersion draft = versionMapper.selectDraftByConfigId(config.getId());
            items.add(buildDetail(config, active, draft));
        }
        return AiModelConfigListVO.builder()
                .globalDisabled(Boolean.TRUE.equals(control.getGlobalDisabled()))
                .globalVersion(control.getVersion())
                .disabledAt(cn.learnloop.system.system.service.UtcTimeUtils.formatUtc(control.getDisabledAt()))
                .disabledBy(control.getDisabledBy() == null ? null : String.valueOf(control.getDisabledBy()))
                .items(items)
                .build();
    }

    // ==================== 审计与通用工具 ====================

    private void guard(LoginUser actor, HttpRequestMeta meta, String requestPath) {
        managementScopeGuard.requireIndependentAdminScope(actor, null, meta, requestPath);
    }

    private void recordAudit(AuditEventType eventType, LoginUser actor, HttpRequestMeta meta,
                             Map<String, Object> detail) {
        auditLogService.recordInCurrentTx(
                eventType,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );
    }

    private void enqueueOutbox(AuditEventType eventType, LoginUser actor, HttpRequestMeta meta,
                               Map<String, Object> detail) {
        auditLogService.enqueueOutboxInCurrentTx(
                eventType,
                actor.getUserId(),
                null,
                actor.getSessionId(),
                actor.getClientType(),
                meta != null ? meta.clientIp() : null,
                true,
                null,
                detail
        );
        auditLogService.scheduleOutboxFlushAfterCommit(MAX_ROWS_OUTBOX_BATCH);
    }

    private static LocalDateTime utcNow() {
        return LocalDateTime.now(ZoneOffset.UTC);
    }

    private static String sha256Hex(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    private record ResolvedParams(String provider,
                                  String baseUrl,
                                  String modelName,
                                  AiCredentialAction action,
                                  String apiKey,
                                  int timeoutMs,
                                  int maxRetries,
                                  Double temperature,
                                  Integer maxOutputTokens,
                                  Integer contextWindow,
                                  Boolean streamEnabled,
                                  String reasoningCompat,
                                  Integer dimensions,
                                  Integer maxInputLength,
                                  Integer maxBatchSize,
                                  Boolean outputDimensionsEnabled,
                                  String inputProcessingVersion) {
    }

    private record PhaseOne(boolean replay,
                            AiModelTestResultVO replayResult,
                            AiModelConfigVersion version,
                            Long idempotencyRecordId) {
    }

    private record ActivationExecution(AiModelType modelType,
                                       Long oldVersionId,
                                       Long newVersionId,
                                       boolean spaceSwitched) {
    }
}
