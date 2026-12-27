package cn.learnloop.system.ai.service.model;

import cn.learnloop.system.ai.domain.entity.AiModelConfigVersion;
import com.openai.client.OpenAIClient;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiEmbeddingModel;

/**
 * 单次构建的模型客户端实例（按 {@code (modelType, configId, versionId)} 复用）。
 * <p>状态：ACTIVE →（热切换）DRAINING → 在途归零后 CLOSED；或 DRAINING 超时/紧急停用 → REVOKED 并取消在途。</p>
 */
public final class AiModelClientInstance {

    public enum State {
        ACTIVE,
        DRAINING,
        REVOKED,
        CLOSED
    }

    private final AiModelConfigVersion version;
    private final boolean ephemeral;
    private final RestrictedHttpClient transport;
    private final OpenAIClient openAiClient;
    private final OpenAiChatModel chatModel;
    private final ChatClient chatClient;
    private final OpenAiEmbeddingModel embeddingModel;
    private final Object lock = new Object();
    private State state = State.ACTIVE;
    private int inFlight = 0;
    private boolean closed = false;
    private Runnable onClosed;

    public AiModelClientInstance(AiModelConfigVersion version,
                                 boolean ephemeral,
                                 RestrictedHttpClient transport,
                                 OpenAIClient openAiClient,
                                 OpenAiChatModel chatModel,
                                 ChatClient chatClient,
                                 OpenAiEmbeddingModel embeddingModel) {
        this.version = version;
        this.ephemeral = ephemeral;
        this.transport = transport;
        this.openAiClient = openAiClient;
        this.chatModel = chatModel;
        this.chatClient = chatClient;
        this.embeddingModel = embeddingModel;
    }

    public long configId() {
        return version.getConfigId();
    }

    public long versionId() {
        return version.getId();
    }

    public String modelType() {
        return version.getModelType();
    }

    RestrictedHttpClient transport() {
        return transport;
    }

    OpenAiChatModel chatModel() {
        return chatModel;
    }

    ChatClient chatClient() {
        return chatClient;
    }

    OpenAiEmbeddingModel embeddingModel() {
        return embeddingModel;
    }

    ModelLease tryAcquire() {
        synchronized (lock) {
            if (state != State.ACTIVE || closed) {
                return null;
            }
            inFlight++;
            return new ModelLease(this, version);
        }
    }

    void release() {
        synchronized (lock) {
            if (inFlight > 0) {
                inFlight--;
            }
            if (!closed && inFlight == 0 && (state == State.DRAINING || ephemeral)) {
                closeInternalLocked();
            }
        }
    }

    /**
     * 正常热切换：停止接收新租约，等待在途完成；无在途时立即关闭。
     */
    public void beginDrain() {
        synchronized (lock) {
            if (state != State.ACTIVE) {
                return;
            }
            state = State.DRAINING;
            if (inFlight == 0) {
                closeInternalLocked();
            }
        }
    }

    /**
     * 排空超时强制关闭：取消剩余在途调用并按 REVOKED 处理。
     */
    public void forceCloseIfDraining() {
        synchronized (lock) {
            if (state != State.DRAINING || closed) {
                return;
            }
            state = State.REVOKED;
            transport.revoke();
            closeInternalLocked();
        }
    }

    /**
     * 紧急停用：取消在途、标记不可交付并立即释放资源。幂等。
     */
    public void revoke() {
        synchronized (lock) {
            if (closed) {
                return;
            }
            state = State.REVOKED;
            transport.revoke();
            closeInternalLocked();
        }
    }

    boolean isDeliverable() {
        synchronized (lock) {
            return !closed && (state == State.ACTIVE || state == State.DRAINING);
        }
    }

    State state() {
        synchronized (lock) {
            return state;
        }
    }

    public boolean isClosed() {
        synchronized (lock) {
            return closed;
        }
    }

    void setOnClosed(Runnable onClosed) {
        Runnable runImmediately = null;
        synchronized (lock) {
            if (closed) {
                runImmediately = onClosed;
            } else {
                this.onClosed = onClosed;
            }
        }
        if (runImmediately != null) {
            try {
                runImmediately.run();
            } catch (Exception ignored) {
                // ignore callback failure
            }
        }
    }

    private void closeInternalLocked() {
        if (closed) {
            return;
        }
        closed = true;
        if (state == State.ACTIVE || state == State.DRAINING) {
            state = State.CLOSED;
        }
        try {
            transport.close();
        } catch (Exception ignored) {
            // ignore resource close failure
        }
        try {
            openAiClient.close();
        } catch (Exception ignored) {
            // ignore resource close failure
        }
        if (onClosed != null) {
            try {
                onClosed.run();
            } catch (Exception ignored) {
                // ignore callback failure
            }
        }
    }
}
