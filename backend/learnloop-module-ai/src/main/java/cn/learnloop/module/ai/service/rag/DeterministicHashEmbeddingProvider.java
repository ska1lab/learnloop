package cn.learnloop.module.ai.service.rag;

import java.util.Locale;

/**
 * 确定性字符 n-gram 哈希向量（无外部 API 依赖，用于离线/CI/本地回退）。
 * 生产环境建议替换为官方 org.springframework.ai OpenAI-compatible EmbeddingModel 实现。
 */
public class DeterministicHashEmbeddingProvider implements EmbeddingProvider {

    private final int dim;

    public DeterministicHashEmbeddingProvider(int dim) {
        this.dim = dim <= 0 ? 64 : dim;
    }

    @Override
    public float[] embed(String text) {
        float[] vec = new float[dim];
        if (text == null || text.isBlank()) {
            return vec;
        }
        String normalized = text.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            vec[Math.floorMod(c * 31, dim)] += 1.0f;
            if (i + 1 < normalized.length()) {
                int bigram = c * 31 + normalized.charAt(i + 1);
                vec[Math.floorMod(bigram, dim)] += 1.5f;
            }
        }
        double norm = 0.0;
        for (float v : vec) {
            norm += v * v;
        }
        norm = Math.sqrt(norm);
        if (norm > 0) {
            for (int i = 0; i < dim; i++) {
                vec[i] = (float) (vec[i] / norm);
            }
        }
        return vec;
    }
}
