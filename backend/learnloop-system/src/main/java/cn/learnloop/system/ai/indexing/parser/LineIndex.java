package cn.learnloop.system.ai.indexing.parser;

import java.util.ArrayList;
import java.util.List;

/**
 * 规范化换行符（仅 \n）后的行号与偏移工具。行号从 1 开始，偏移为 UTF-16 下标。
 */
final class LineIndex {

    record Line(int number, int start, int end, String content) {
    }

    private LineIndex() {
    }

    static List<Line> lines(String text) {
        List<Line> lines = new ArrayList<>();
        if (text == null || text.isEmpty()) {
            return lines;
        }
        int lineNumber = 1;
        int start = 0;
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n') {
                lines.add(new Line(lineNumber++, start, i, text.substring(start, i)));
                start = i + 1;
            }
        }
        if (start < text.length()) {
            lines.add(new Line(lineNumber, start, text.length(), text.substring(start)));
        }
        return lines;
    }

    static int countNewlines(String text, int from, int to) {
        int count = 0;
        int end = Math.min(to, text.length());
        for (int i = Math.max(from, 0); i < end; i++) {
            if (text.charAt(i) == '\n') {
                count++;
            }
        }
        return count;
    }
}
