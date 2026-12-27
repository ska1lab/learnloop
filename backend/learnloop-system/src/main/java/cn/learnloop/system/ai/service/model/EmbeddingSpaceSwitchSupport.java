package cn.learnloop.system.ai.service.model;

/**
 * 向量空间语义切换 SPI（基线无实现，E06 提供重建能力后实现）。
 * <p>实现方在启用事务内被调用，可登记同事务的重建任务；若抛异常则整个启用事务回滚并保持原生效状态。</p>
 */
public interface EmbeddingSpaceSwitchSupport {

    void prepareSwitch(EmbeddingSpaceSwitchContext context);
}
