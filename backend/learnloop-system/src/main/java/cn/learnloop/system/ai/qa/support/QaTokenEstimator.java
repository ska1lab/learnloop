package cn.learnloop.system.ai.qa.support;

/**
 * 轻量 token 估算：中日韩表意字符约 1 token/字，其余字符按 4 字符/token 向上取整。
 * 仅用于本地上下文与证据预算，不替代供应商真实计数。
 */
public final class QaTokenEstimator {

    private QaTokenEstimator() {
    }

    public static int estimate(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        int cjk = 0;
        int other = 0;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            i += Character.charCount(cp);
            if (Character.isIdeographic(cp) || isFullWidthPunctuation(cp)) {
                cjk++;
            } else if (!Character.isWhitespace(cp)) {
                other++;
            }
        }
        return cjk + (other + 3) / 4;
    }

    private static boolean isFullWidthPunctuation(int cp) {
        return (cp >= 0x3000 && cp <= 0x303F) || (cp >= 0xFF00 && cp <= 0xFFEF);
    }
}
