package cn.learnloop.system.ai.service.model;

/**
 * 模型服务返回重定向；策略禁止跟随，不向第二目标发出请求。不可重试。
 */
public class AiRedirectBlockedException extends RuntimeException {

    public AiRedirectBlockedException() {
        super("AI outbound redirect blocked");
    }
}
