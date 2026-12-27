package cn.learnloop.system.ai.service.monitoring;

/**
 * 模型返回结构不满足探针/调用预期（空文本、空向量或非有限数值）。
 */
public class AiMalformedResponseException extends RuntimeException {

    public AiMalformedResponseException() {
        super("malformed model response");
    }
}
