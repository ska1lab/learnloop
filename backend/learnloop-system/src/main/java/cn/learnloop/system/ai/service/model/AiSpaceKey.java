package cn.learnloop.system.ai.service.model;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/**
 * 向量语义空间键：provider + 模型名 + 实测模型修订 + 维度 + 输入处理版本的 SHA-256。
 * <p>同维度不同模型必然得到不同空间 ID；仅更换密钥/超时/重试参数时语义键不变，可复用空间。</p>
 */
public final class AiSpaceKey {

    private static final char SEPARATOR = '\u001F';

    private AiSpaceKey() {
    }

    public static String compute(String provider,
                                 String modelName,
                                 String observedModelRevision,
                                 int dimensions,
                                 String inputProcessingVersion) {
        if (isBlank(provider) || isBlank(modelName) || isBlank(observedModelRevision)
                || isBlank(inputProcessingVersion) || dimensions <= 0) {
            throw new IllegalArgumentException("incomplete embedding space identity");
        }
        String canonical = provider + SEPARATOR + modelName + SEPARATOR + observedModelRevision
                + SEPARATOR + dimensions + SEPARATOR + inputProcessingVersion;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(canonical.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 unavailable");
        }
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
