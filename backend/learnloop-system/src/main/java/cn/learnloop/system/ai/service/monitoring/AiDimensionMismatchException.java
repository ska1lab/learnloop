package cn.learnloop.system.ai.service.monitoring;

/**
 * 向量维度与配置不一致（非有限数值或实测长度不符）。
 */
public class AiDimensionMismatchException extends RuntimeException {

    public AiDimensionMismatchException() {
        super("embedding dimension mismatch");
    }
}
