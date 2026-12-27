package cn.learnloop.system.ai.service.model;

/**
 * 向量空间切换上下文（同一事务内传给 {@link EmbeddingSpaceSwitchSupport}）。
 */
public record EmbeddingSpaceSwitchContext(long configId,
                                          int versionNo,
                                          Long actorUserId,
                                          long previousSpaceId,
                                          String previousSpaceKey,
                                          long nextSpaceId,
                                          String nextSpaceKey,
                                          String provider,
                                          String modelName,
                                          String observedModelRevision,
                                          int dimensions,
                                          String inputProcessingVersion) {
}
