package cn.learnloop.module.infra.service.model;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.module.infra.dal.dataobject.InfraAiModelConfigDO;
import cn.learnloop.module.infra.dal.mapper.InfraAiModelConfigMapper;
import cn.learnloop.module.infra.enums.InfraErrorCodeConstants;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Set;

/**
 * AI 模型配置服务（对话 / Embedding / 重排模型）。
 */
public class AiModelConfigService {

    private static final Set<String> VALID_TYPES = Set.of("chat", "embedding", "rerank");

    private final InfraAiModelConfigMapper modelConfigMapper;
    private final ApiKeyProtector apiKeyProtector;

    public AiModelConfigService(InfraAiModelConfigMapper modelConfigMapper, ApiKeyProtector apiKeyProtector) {
        this.modelConfigMapper = modelConfigMapper;
        this.apiKeyProtector = apiKeyProtector;
    }

    public List<InfraAiModelConfigDO> list() {
        return modelConfigMapper.selectList(null);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(String name, String modelType, String provider, String baseUrl, String modelName,
                       String plainApiKey, String apiKeyEnvVar, Boolean enabled, Boolean isDefault, String remark) {
        if (!VALID_TYPES.contains(modelType)) {
            throw new ServiceException(InfraErrorCodeConstants.AI_MODEL_TYPE_INVALID);
        }
        if (Boolean.TRUE.equals(isDefault)) {
            modelConfigMapper.clearDefaultByModelType(modelType);
        }
        InfraAiModelConfigDO config = new InfraAiModelConfigDO();
        config.setName(name);
        config.setModelType(modelType);
        config.setProvider(StringUtils.hasText(provider) ? provider : "openai-compatible");
        config.setBaseUrl(baseUrl);
        config.setModelName(modelName);
        if (StringUtils.hasText(plainApiKey)) {
            config.setApiKeyEncrypted(apiKeyProtector.encrypt(plainApiKey));
            config.setApiKeyMasked(ApiKeyProtector.mask(plainApiKey));
        } else {
            config.setApiKeyEncrypted("");
            config.setApiKeyMasked("");
        }
        config.setApiKeyEnvVar(apiKeyEnvVar == null ? "" : apiKeyEnvVar);
        config.setEnabled(enabled == null || enabled);
        config.setIsDefault(Boolean.TRUE.equals(isDefault));
        config.setRemark(remark == null ? "" : remark);
        modelConfigMapper.insert(config);
        return config.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        if (modelConfigMapper.selectById(id) == null) {
            throw new ServiceException(InfraErrorCodeConstants.AI_MODEL_NOT_EXISTS);
        }
        modelConfigMapper.deleteById(id);
    }
}
