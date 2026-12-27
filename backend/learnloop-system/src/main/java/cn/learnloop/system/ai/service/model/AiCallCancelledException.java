package cn.learnloop.system.ai.service.model;

/**
 * 模型调用因停用/关闭被取消；迟到的结果/异常按取消处理且不交付。
 */
public class AiCallCancelledException extends RuntimeException {

    public AiCallCancelledException() {
        super("AI call cancelled");
    }
}
