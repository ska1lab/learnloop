package cn.learnloop.module.ai.service.rag;

/**
 * Embedding 扩展点（生产环境可接入官方 org.springframework.ai EmbeddingModel）。
 */
@FunctionalInterface
public interface EmbeddingProvider {

    float[] embed(String text);

    static String toPgVectorLiteral(float[] vector) {
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(vector[i]);
        }
        sb.append(']');
        return sb.toString();
    }
}
