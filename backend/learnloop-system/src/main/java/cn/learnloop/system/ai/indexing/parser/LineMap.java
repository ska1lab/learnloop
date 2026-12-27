package cn.learnloop.system.ai.indexing.parser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 原文文本偏移到源文件行号的映射，用于保留折叠软换行或围栏代码块内容起始行的真实行号。
 */
final class LineMap {

    private final int[] offsets;
    private final int[] lines;

    private LineMap(int[] offsets, int[] lines) {
        this.offsets = offsets;
        this.lines = lines;
    }

    static LineMap sequentialLines(String text, int firstLine) {
        if (text == null || text.isEmpty()) {
            return null;
        }
        List<int[]> transitions = new ArrayList<>();
        int line = firstLine;
        transitions.add(new int[]{0, line});
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) == '\n' && i + 1 < text.length()) {
                line++;
                transitions.add(new int[]{i + 1, line});
            }
        }
        return fromTransitions(transitions, text.length());
    }

    static LineMap fromTransitions(List<int[]> transitions, int textLength) {
        if (transitions == null || transitions.isEmpty() || textLength <= 0) {
            return null;
        }
        int[] preparedOffsets = new int[transitions.size()];
        int[] preparedLines = new int[transitions.size()];
        int count = 0;
        for (int[] transition : transitions) {
            int offset = Math.max(0, Math.min(textLength - 1, transition[0]));
            int line = transition[1];
            if (count > 0 && offset < preparedOffsets[count - 1]) {
                continue;
            }
            if (count > 0 && offset == preparedOffsets[count - 1]) {
                preparedLines[count - 1] = line;
                continue;
            }
            preparedOffsets[count] = offset;
            preparedLines[count] = line;
            count++;
        }
        if (count == 0) {
            return null;
        }
        return new LineMap(Arrays.copyOf(preparedOffsets, count), Arrays.copyOf(preparedLines, count));
    }

    int lineAt(int offset) {
        if (offset <= offsets[0]) {
            return lines[0];
        }
        int index = Arrays.binarySearch(offsets, offset);
        if (index >= 0) {
            return lines[index];
        }
        int insertion = -index - 2;
        return insertion >= 0 ? lines[insertion] : lines[0];
    }

    /**
     * 去除原文前导空白后，将行映射平移到新的文本坐标。
     */
    LineMap shifted(int rawStart, int newLength) {
        if (newLength <= 0) {
            return null;
        }
        List<int[]> transitions = new ArrayList<>();
        transitions.add(new int[]{0, lineAt(rawStart)});
        for (int i = 0; i < offsets.length; i++) {
            int shiftedOffset = offsets[i] - rawStart;
            if (shiftedOffset > 0 && shiftedOffset < newLength) {
                transitions.add(new int[]{shiftedOffset, lines[i]});
            }
        }
        return fromTransitions(transitions, newLength);
    }

    void appendTransitions(int delta, List<int[]> out) {
        for (int i = 0; i < offsets.length; i++) {
            out.add(new int[]{offsets[i] + delta, lines[i]});
        }
    }
}
