package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.domain.enums.AiFailureCategory;
import cn.learnloop.system.ai.domain.enums.AiModelType;

/**
 * 调用前无法取得可用模型租约（全局停用、无生效配置、凭据不可用、出口拒绝或客户端构建失败）。
 */
public class AiLeaseUnavailableException extends RuntimeException {

    private final AiFailureCategory category;
    private final AiModelType modelType;
    private final Long configId;
    private final Long versionId;

    public AiLeaseUnavailableException(AiFailureCategory category,
                                       AiModelType modelType,
                                       Long configId,
                                       Long versionId) {
        super(category.name());
        this.category = category;
        this.modelType = modelType;
        this.configId = configId;
        this.versionId = versionId;
    }

    public AiFailureCategory getCategory() {
        return category;
    }

    public AiModelType getModelType() {
        return modelType;
    }

    public Long getConfigId() {
        return configId;
    }

    public Long getVersionId() {
        return versionId;
    }
}
