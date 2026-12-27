package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.config.AiProperties;
import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.entity.AiRuntimeControl;
import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import cn.learnloop.system.ai.mapper.AiModelConfigVersionMapper;
import cn.learnloop.system.ai.mapper.AiRuntimeControlMapper;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 动态模型客户端注册表。
 * <p>按 {@code (modelType, configId, versionId)} 复用客户端；每次取得租约前读取运行控制与当前生效版本，
 * 保证热切换/停用后新请求只走新状态。热切换旧实例进入 DRAINING 等待在途完成或超时强制关闭；
 * 紧急停用立即撤销对应实例并取消在途调用。</p>
 */
@Slf4j
@Component
public class DynamicAiModelRegistry {

    private final AiRuntimeControlMapper runtimeControlMapper;
    private final AiModelConfigVersionMapper versionMapper;
    private final AiModelClientFactory clientFactory;
    private final long drainTimeoutMs;
    private final Map<String, AiModelClientInstance> instances = new ConcurrentHashMap<>();
    private final Set<AiModelClientInstance> ephemeralInstances = ConcurrentHashMap.newKeySet();
    private final Object buildLock = new Object();
    private final ScheduledExecutorService drainScheduler;

    public DynamicAiModelRegistry(AiRuntimeControlMapper runtimeControlMapper,
                                  AiModelConfigVersionMapper versionMapper,
                                  AiModelClientFactory clientFactory,
                                  AiProperties properties) {
        this.runtimeControlMapper = runtimeControlMapper;
        this.versionMapper = versionMapper;
        this.clientFactory = clientFactory;
        Duration drainTimeout = properties.getRegistry() != null ? properties.getRegistry().getDrainTimeout() : null;
        this.drainTimeoutMs = drainTimeout == null || drainTimeout.isNegative() || drainTimeout.isZero()
                ? 30_000L
                : Math.max(1L, drainTimeout.toMillis());
        this.drainScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "ai-model-drain");
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * 取得当前生效版本的模型租约。返回或抛出 {@link AiLeaseUnavailableException}，绝不携带敏感信息。
     */
    public ModelLease acquire(AiModelType modelType) {
        if (modelType == null) {
            throw new AiLeaseUnavailableException(AiFailureCategory.MODEL_UNAVAILABLE, null, null, null);
        }
        AiRuntimeControl control;
        AiModelConfigVersion active;
        try {
            control = runtimeControlMapper.selectControl();
            if (control == null || Boolean.TRUE.equals(control.getGlobalDisabled())) {
                throw new AiLeaseUnavailableException(AiFailureCategory.MODEL_UNAVAILABLE, modelType, null, null);
            }
            active = versionMapper.selectActiveByModelType(modelType.name());
        } catch (DataAccessException ex) {
            throw new AiLeaseUnavailableException(AiFailureCategory.UNKNOWN, modelType, null, null);
        }
        if (active == null || active.getId() == null || active.getConfigId() == null) {
            throw new AiLeaseUnavailableException(AiFailureCategory.MODEL_UNAVAILABLE, modelType, null, null);
        }
        return acquireCached(active);
    }

    /**
     * 为草稿版本的连通性测试构建一次性租约（不入缓存，但纳入停用撤销范围）。
     */
    public ModelLease acquireEphemeral(AiModelConfigVersion version, int timeoutMs, int maxRetries) {
        if (version == null) {
            throw new AiLeaseUnavailableException(AiFailureCategory.MODEL_UNAVAILABLE, null, null, null);
        }
        AiModelType modelType = AiModelType.fromCode(version.getModelType());
        if (modelType == null) {
            throw new AiLeaseUnavailableException(AiFailureCategory.MODEL_UNAVAILABLE, null,
                    version.getConfigId(), version.getId());
        }
        ephemeralInstances.removeIf(AiModelClientInstance::isClosed);
        AiModelClientInstance instance;
        try {
            instance = clientFactory.create(version, true, timeoutMs, maxRetries);
        } catch (RuntimeException ex) {
            throw mapBuildFailure(ex, modelType, version);
        }
        ephemeralInstances.add(instance);
        instance.setOnClosed(() -> ephemeralInstances.remove(instance));
        ModelLease lease = instance.tryAcquire();
        if (lease == null) {
            ephemeralInstances.remove(instance);
            throw new AiLeaseUnavailableException(AiFailureCategory.MODEL_UNAVAILABLE, modelType,
                    version.getConfigId(), version.getId());
        }
        return lease;
    }

    private ModelLease acquireCached(AiModelConfigVersion active) {
        AiModelType modelType = AiModelType.fromCode(active.getModelType());
        if (modelType == null) {
            throw new AiLeaseUnavailableException(AiFailureCategory.MODEL_UNAVAILABLE, null,
                    active.getConfigId(), active.getId());
        }
        String key = keyOf(active);
        for (int attempt = 0; attempt < 3; attempt++) {
            AiModelClientInstance existing = instances.get(key);
            if (existing != null) {
                ModelLease lease = existing.tryAcquire();
                if (lease != null) {
                    return lease;
                }
                instances.remove(key, existing);
            }
            synchronized (buildLock) {
                existing = instances.get(key);
                if (existing != null) {
                    ModelLease lease = existing.tryAcquire();
                    if (lease != null) {
                        return lease;
                    }
                    instances.remove(key, existing);
                }
                AiModelClientInstance created;
                try {
                    created = clientFactory.create(active, false);
                } catch (RuntimeException ex) {
                    throw mapBuildFailure(ex, modelType, active);
                }
                created.setOnClosed(() -> instances.remove(key, created));
                // 新生效实例构建成功后，旧版本实例停止接收新租约并排空（兼容多实例/直接改库场景）
                drainStaleSameType(modelType, created, false);
                instances.put(key, created);
                ModelLease lease = created.tryAcquire();
                if (lease != null) {
                    return lease;
                }
            }
        }
        throw new AiLeaseUnavailableException(AiFailureCategory.MODEL_UNAVAILABLE, modelType,
                active.getConfigId(), active.getId());
    }

    private AiLeaseUnavailableException mapBuildFailure(RuntimeException ex,
                                                        AiModelType modelType,
                                                        AiModelConfigVersion version) {
        AiFailureCategory category;
        if (ex instanceof AiCredentialUnavailableException) {
            category = AiFailureCategory.CREDENTIAL_UNAVAILABLE;
        } else if (ex instanceof AiOutboundBlockedException || ex instanceof AiTargetRejectedException) {
            category = AiFailureCategory.OUTBOUND_BLOCKED;
        } else {
            category = AiFailureCategory.UNKNOWN;
        }
        return new AiLeaseUnavailableException(category, modelType, version.getConfigId(), version.getId());
    }

    /**
     * 正常启用提交后的注册表切换。若产生向量空间切换，旧实例直接撤销而不是排空。
     */
    public void onActivated(AiModelType modelType, Long oldVersionId, Long newVersionId, boolean spaceSwitched) {
        if (modelType == null) {
            return;
        }
        String prefix = modelType.name() + ":";
        List<Map.Entry<String, AiModelClientInstance>> affected = new ArrayList<>();
        for (Map.Entry<String, AiModelClientInstance> entry : instances.entrySet()) {
            if (!entry.getKey().startsWith(prefix)) {
                continue;
            }
            AiModelClientInstance instance = entry.getValue();
            if (newVersionId != null && instance.versionId() == newVersionId) {
                continue;
            }
            affected.add(entry);
        }
        for (Map.Entry<String, AiModelClientInstance> entry : affected) {
            if (instances.remove(entry.getKey(), entry.getValue())) {
                transitionInstance(entry.getValue(), spaceSwitched);
            }
        }
        if (spaceSwitched) {
            List<AiModelClientInstance> ephemeral = new ArrayList<>();
            for (AiModelClientInstance instance : ephemeralInstances) {
                if (modelType.name().equals(instance.modelType())) {
                    ephemeral.add(instance);
                }
            }
            for (AiModelClientInstance instance : ephemeral) {
                ephemeralInstances.remove(instance);
                instance.revoke();
            }
        }
    }

    /**
     * 单模型紧急停用：撤销该配置的所有缓存/一次性实例并取消在途。
     */
    public void revokeConfig(long configId) {
        for (Map.Entry<String, AiModelClientInstance> entry : new ArrayList<>(instances.entrySet())) {
            if (entry.getValue().configId() == configId && instances.remove(entry.getKey(), entry.getValue())) {
                entry.getValue().revoke();
            }
        }
        for (AiModelClientInstance instance : new ArrayList<>(ephemeralInstances)) {
            if (instance.configId() == configId) {
                ephemeralInstances.remove(instance);
                instance.revoke();
            }
        }
    }

    /**
     * 全局紧急停用：撤销全部缓存与一次性实例并取消在途。
     */
    public void revokeAll() {
        for (Map.Entry<String, AiModelClientInstance> entry : new ArrayList<>(instances.entrySet())) {
            if (instances.remove(entry.getKey(), entry.getValue())) {
                entry.getValue().revoke();
            }
        }
        for (AiModelClientInstance instance : new ArrayList<>(ephemeralInstances)) {
            ephemeralInstances.remove(instance);
            instance.revoke();
        }
    }

    public int cachedInstanceCount() {
        return instances.size();
    }

    public int ephemeralInstanceCount() {
        return ephemeralInstances.size();
    }

    private void drainStaleSameType(AiModelType modelType, AiModelClientInstance current, boolean revoke) {
        String prefix = modelType.name() + ":";
        for (Map.Entry<String, AiModelClientInstance> entry : new ArrayList<>(instances.entrySet())) {
            if (!entry.getKey().startsWith(prefix)) {
                continue;
            }
            AiModelClientInstance candidate = entry.getValue();
            if (candidate == current || candidate.configId() == current.configId()
                    && candidate.versionId() == current.versionId()) {
                continue;
            }
            if (instances.remove(entry.getKey(), candidate)) {
                transitionInstance(candidate, revoke);
            }
        }
    }

    private void transitionInstance(AiModelClientInstance instance, boolean revoke) {
        if (revoke) {
            instance.revoke();
            return;
        }
        instance.beginDrain();
        drainScheduler.schedule(instance::forceCloseIfDraining, drainTimeoutMs, TimeUnit.MILLISECONDS);
    }

    private static String keyOf(AiModelConfigVersion version) {
        return version.getModelType() + ":" + version.getConfigId() + ":" + version.getId();
    }

    @PreDestroy
    public void shutdown() {
        try {
            revokeAll();
        } catch (Exception ex) {
            log.warn("[ai][registry shutdown revoke failed err={}]", ex.getClass().getSimpleName());
        }
        drainScheduler.shutdownNow();
    }
}
