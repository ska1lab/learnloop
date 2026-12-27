package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import cn.learnloop.system.ai.domain.enums.AiModelType;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.openai.OpenAiChatModel;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 模型调用租约。请求取得租约后使用对应版本的客户端，结束时释放并复核结果是否仍可交付。
 */
public final class ModelLease implements AutoCloseable {

    private final AiModelClientInstance owner;
    private final AiModelConfigVersion version;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    ModelLease(AiModelClientInstance owner, AiModelConfigVersion version) {
        this.owner = owner;
        this.version = version;
    }

    public long configId() {
        return version.getConfigId();
    }

    public long versionId() {
        return version.getId();
    }

    public int versionNo() {
        return version.getVersionNo();
    }

    public AiModelType modelType() {
        return AiModelType.fromCode(version.getModelType());
    }

    public String modelName() {
        return version.getModelName();
    }

    public String baseUrl() {
        return version.getBaseUrl();
    }

    public AiModelConfigVersion versionSnapshot() {
        return version;
    }

    public OpenAiChatModel chatModel() {
        return owner.chatModel();
    }

    public ChatClient chatClient() {
        return owner.chatClient();
    }

    public EmbeddingModel embeddingModel() {
        return owner.embeddingModel();
    }

    public RestrictedHttpClient transport() {
        return owner.transport();
    }

    /**
     * 是否仍可交付结果：正常热切换排空中的旧租约可交付；被撤销/关闭的配置不可交付。
     */
    public boolean isDeliverable() {
        return !closed.get() && owner.isDeliverable();
    }

    @Override
    public void close() {
        if (closed.compareAndSet(false, true)) {
            owner.release();
        }
    }
}
