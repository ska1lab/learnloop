package cn.learnloop.system.ai.indexing.support;

import cn.learnloop.system.ai.indexing.parser.ParseLimits;

/**
 * 确定性分块档位解析：无模型或模型输入上限充足时使用默认档位以复用既有 chunk set；
 * 模型输入上限较小时按固定公式推导更小档位，并把档位签名纳入 chunk set 复用键。
 */
public final class ChunkingProfileResolver {

    public static final String PARSER_VERSION = "e04-parser-v1";
    private static final int CONTEXT_RESERVE = 100;
    private static final int MIN_MAX_CHARS = 100;

    private ChunkingProfileResolver() {
    }

    public record ResolvedChunking(ParseLimits.ChunkLimits limits, String profile) {
    }

    public static ResolvedChunking resolve(Integer maxInputLength) {
        ParseLimits.ChunkLimits defaults = ParseLimits.ChunkLimits.defaults();
        if (maxInputLength == null || maxInputLength >= defaults.maxChars() + CONTEXT_RESERVE) {
            return new ResolvedChunking(defaults, signature(defaults));
        }
        int maxChars = Math.min(defaults.maxChars(), maxInputLength - CONTEXT_RESERVE);
        if (maxChars < MIN_MAX_CHARS) {
            throw new IllegalArgumentException("模型最大输入长度过小，无法生成可复用切片档位");
        }
        int targetChars = Math.min(defaults.targetChars(), Math.max(20, (maxChars * 5) / 6));
        int minChars = Math.min(defaults.minChars(), Math.max(10, (targetChars * 4) / 5));
        if (minChars > targetChars) {
            minChars = targetChars;
        }
        int overlapChars = Math.min(defaults.overlapChars(), Math.max(0, targetChars / 5));
        if (overlapChars >= targetChars) {
            overlapChars = Math.max(0, targetChars - 1);
        }
        int shortMergeChars = Math.min(defaults.shortMergeChars(), Math.max(0, minChars / 2));
        ParseLimits.ChunkLimits limits = new ParseLimits.ChunkLimits(
                targetChars, minChars, maxChars, overlapChars, shortMergeChars);
        return new ResolvedChunking(limits, signature(limits));
    }

    public static String signature(ParseLimits.ChunkLimits limits) {
        return EmbeddingInputBuilder.EMBEDDING_INPUT_VERSION + ":"
                + limits.targetChars() + "/" + limits.minChars() + "/" + limits.maxChars()
                + "/" + limits.overlapChars() + "/" + limits.shortMergeChars();
    }
}
