package cn.learnloop.system.ai.indexing.parser;

import java.util.ArrayList;
import java.util.List;

/**
 * 解析器共用的纯文本规范化与位置格式化工具。所有结果保持为纯文本，不生成 HTML。
 */
final class ParserSupport {

    static final String PATH_SEPARATOR = " › ";
    static final String TABLE_CELL_SEPARATOR = " | ";
    static final String TITLE_SEPARATOR = " · ";
    static final int MAX_HEADING_TITLE_CHARS = 4_096;
    static final int MAX_HEADING_PATH_CHARS = 16_384;

    private ParserSupport() {
    }

    static void validateHeadingTitle(String title) {
        if (title != null && title.length() > MAX_HEADING_TITLE_CHARS) {
            throw failure(ParseFailureCode.LIMIT_EXCEEDED, "标题长度超过上限");
        }
    }

    static String validateHeadingPath(String joinedPath) {
        if (joinedPath != null && joinedPath.length() > MAX_HEADING_PATH_CHARS) {
            throw failure(ParseFailureCode.LIMIT_EXCEEDED, "标题路径长度超过上限");
        }
        return joinedPath == null ? "" : joinedPath;
    }

    /**
     * 统一提取文本的换行符并移除 NUL，不解释任何标记语言。
     */
    static String normalizeExtracted(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n').replace("\u0000", "");
        return normalized;
    }

    static String normalizeSingleLine(String raw) {
        if (raw == null) {
            return "";
        }
        String normalized = normalizeExtracted(raw).replace('\n', ' ').replace('\t', ' ');
        StringBuilder sb = new StringBuilder(normalized.length());
        boolean lastSpace = false;
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (Character.isWhitespace(c)) {
                if (!lastSpace && sb.length() > 0) {
                    sb.append(' ');
                    lastSpace = true;
                }
            } else {
                sb.append(c);
                lastSpace = false;
            }
        }
        return sb.toString().strip();
    }

    static String normalizeCell(String raw) {
        String normalized = normalizeExtracted(raw).replace('\n', ' ').replace('\t', ' ');
        return normalized.strip();
    }

    static String joinPath(List<String> headingPath) {
        if (headingPath == null || headingPath.isEmpty()) {
            return "";
        }
        List<String> nonBlank = new ArrayList<>();
        for (String part : headingPath) {
            if (part != null && !part.isBlank()) {
                nonBlank.add(part.strip());
            }
        }
        return String.join(PATH_SEPARATOR, nonBlank);
    }

    static String formatLineLocation(List<String> headingPath, int lineStart, int lineEnd) {
        return formatLineLocation(joinPath(headingPath), lineStart, lineEnd);
    }

    static String formatLineLocation(String joinedPath, int lineStart, int lineEnd) {
        String range = lineRangeText(lineStart, lineEnd);
        return joinedPath == null || joinedPath.isEmpty() ? range : joinedPath + TITLE_SEPARATOR + range;
    }

    static String lineRangeText(int lineStart, int lineEnd) {
        return lineStart == lineEnd
                ? "第 " + lineStart + " 行"
                : "第 " + lineStart + "–" + lineEnd + " 行";
    }

    static String renderTableRow(List<String> cells) {
        return String.join(TABLE_CELL_SEPARATOR, cells);
    }

    static String renderTable(List<List<String>> rows) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < rows.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(renderTableRow(rows.get(i)));
        }
        return sb.toString();
    }

    static boolean isBlankText(String text) {
        return text == null || text.isBlank();
    }

    static MaterialParseException failure(ParseFailureCode code, String message) {
        return new MaterialParseException(code, message);
    }
}
