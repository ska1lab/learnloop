package cn.learnloop.system.ai.indexing.support;

/**
 * 向量数值与字面量校验：应用层限定 128–4096 维、有限数值且非零向量；
 * pgvector 写入使用 {@code [v1,v2]} 字面量并交由 PostgreSQL {@code vector_dims} 二次校验。
 */
public final class VectorLiteralValidator {

    public static final int MIN_DIMENSIONS = 128;
    public static final int MAX_DIMENSIONS = 4096;

    private VectorLiteralValidator() {
    }

    public static boolean validDimensions(Integer dimensions) {
        return dimensions != null && dimensions >= MIN_DIMENSIONS && dimensions <= MAX_DIMENSIONS;
    }

    public static void validate(float[] vector, int expectedDimensions) {
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("向量不能为空");
        }
        if (!validDimensions(expectedDimensions)) {
            throw new IllegalArgumentException("向量维度配置超出支持范围");
        }
        if (vector.length != expectedDimensions) {
            throw new IllegalArgumentException("向量维度与配置不一致");
        }
        boolean nonZero = false;
        for (float value : vector) {
            if (!Float.isFinite(value)) {
                throw new IllegalArgumentException("向量包含非有限数值");
            }
            if (value != 0.0f) {
                nonZero = true;
            }
        }
        if (!nonZero) {
            throw new IllegalArgumentException("向量不能为零向量");
        }
    }

    public static boolean isFinite(float[] vector) {
        if (vector == null) {
            return false;
        }
        for (float value : vector) {
            if (!Float.isFinite(value)) {
                return false;
            }
        }
        return true;
    }

    public static String toLiteral(float[] vector) {
        if (vector == null || vector.length == 0) {
            throw new IllegalArgumentException("向量不能为空");
        }
        if (!isFinite(vector)) {
            throw new IllegalArgumentException("向量包含非有限数值");
        }
        StringBuilder sb = new StringBuilder(vector.length * 12 + 2);
        sb.append('[');
        for (int i = 0; i < vector.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(Float.toString(vector[i]));
        }
        sb.append(']');
        return sb.toString();
    }

    public static String validateAndFormat(float[] vector, int expectedDimensions) {
        validate(vector, expectedDimensions);
        return toLiteral(vector);
    }
}
