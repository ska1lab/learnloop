package cn.learnloop.module.ai.service.rag;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 课程级 RAG 参数配置（前缀：learnloop.ai.rag）。
 */
@Data
@ConfigurationProperties(prefix = "learnloop.ai.rag")
public class RagProperties {

    /** 切片最大字符数 */
    private int chunkSize = 400;

    /** 切片重叠字符数 */
    private int chunkOverlap = 60;

    /** 检索 Top-K */
    private int topK = 5;

    /** 拒答相似度阈值：低于该阈值直接拒答 */
    private double similarityThreshold = 0.25;

    /** 默认向量维度（与 sql/04_ai_schema.sql VECTOR(64) 对齐） */
    private int embeddingDim = 64;
}
