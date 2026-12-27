package cn.learnloop.system.ai.indexing.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 中文友好分块器：只在单个原文单元内切分，不跨单元；切片内容严格是单元原文的连续子串。
 * 递归边界优先级：换行 → 句末标点 → 次级标点 → 字素边界；相邻块在预算内重叠，短尾块按阈值合并。
 */
final class TextChunker {

    private TextChunker() {
    }

    static List<DocumentChunk> chunk(List<SourceUnit> units, ParseContext context) {
        return chunk(units, Map.of(), context);
    }

    static List<DocumentChunk> chunk(ParseDraft draft, ParseContext context) {
        return chunk(draft.units, draft.lineMaps, context);
    }

    private static List<DocumentChunk> chunk(List<SourceUnit> units, Map<Integer, LineMap> lineMaps,
                                             ParseContext context) {
        List<DocumentChunk> chunks = new ArrayList<>();
        ContextCache cache = new ContextCache();
        for (SourceUnit unit : units) {
            context.checkDeadline();
            String text = unit.text();
            if (text.isBlank()) {
                continue;
            }
            String baseContext = baseContext(unit.location(), cache);
            chunkUnit(unit, baseContext, lineMaps.get(unit.unitIndex()), context, chunks);
        }
        return chunks;
    }

    private static void chunkUnit(SourceUnit unit, String baseContext, LineMap lineMap,
                                  ParseContext context, List<DocumentChunk> chunks) {
        String text = unit.text();
        if (!baseContext.isEmpty()) {
            context.addDerivedChars(baseContext.length());
        }
        int cursor = 0;
        for (ContentBlock block : unit.blocks()) {
            if (!isChunkableTable(unit, block)) {
                continue;
            }
            int blockStart = block.startOffset();
            int blockEnd = block.endOffset();
            if (blockStart < cursor || blockEnd > text.length()) {
                continue;
            }
            if (blockStart > cursor) {
                chunkGenericRange(unit, baseContext, lineMap, context, chunks, cursor, blockStart);
            }
            chunkTable(unit, block, blockStart, blockEnd, baseContext, context, chunks);
            cursor = blockEnd;
        }
        if (cursor < text.length()) {
            chunkGenericRange(unit, baseContext, lineMap, context, chunks, cursor, text.length());
        }
    }

    /**
     * 仅当表格块在单元文本中的偏移与内容完全吻合时才按行组切分，避免混合内容幻灯片/章节中的表格退化为普通分块。
     */
    private static boolean isChunkableTable(SourceUnit unit, ContentBlock block) {
        if (block.type() != BlockType.TABLE || block.rows().isEmpty()) {
            return false;
        }
        int start = block.startOffset();
        int end = block.endOffset();
        String text = unit.text();
        if (start < 0 || start >= end || end > text.length()) {
            return false;
        }
        String blockText = block.text();
        if (!blockText.equals(ParserSupport.renderTable(block.rows()))) {
            return false;
        }
        return text.substring(start, end).equals(blockText);
    }

    private static void chunkGenericRange(SourceUnit unit, String baseContext, LineMap lineMap,
                                          ParseContext context, List<DocumentChunk> chunks,
                                          int rangeStart, int rangeEnd) {
        if (rangeStart >= rangeEnd) {
            return;
        }
        String text = unit.text();
        ParseLimits.ChunkLimits limits = context.limits().chunk();
        List<int[]> ranges = packRange(text, rangeStart, rangeEnd, limits, context);
        boolean lineAware = unit.location().lineStart() != null;
        int previousStart = -1;
        for (int i = 0; i < ranges.size(); i++) {
            context.checkDeadline();
            int baseStart = ranges.get(i)[0];
            int baseEnd = ranges.get(i)[1];
            int start = i == 0 ? baseStart : overlapStart(text, baseStart, baseEnd, previousStart, limits);
            String content = text.substring(start, baseEnd);
            if (content.isBlank()) {
                continue;
            }
            SourceLocation location = unit.location();
            String display = unit.displayLocation();
            if (lineAware) {
                int firstContentIndex = start;
                while (firstContentIndex < baseEnd && text.charAt(firstContentIndex) == '\n') {
                    firstContentIndex++;
                }
                int lastContentIndex = baseEnd - 1;
                while (lastContentIndex > firstContentIndex && text.charAt(lastContentIndex) == '\n') {
                    lastContentIndex--;
                }
                int startLine;
                int endLine;
                if (lineMap != null) {
                    startLine = lineMap.lineAt(firstContentIndex);
                    endLine = lineMap.lineAt(lastContentIndex);
                } else {
                    int lineOffset = unit.location().lineStart();
                    startLine = lineOffset + LineIndex.countNewlines(text, 0, firstContentIndex);
                    endLine = lineOffset + LineIndex.countNewlines(text, 0, lastContentIndex);
                }
                location = unit.location().withLines(startLine, endLine);
                display = ParserSupport.formatLineLocation(baseContext, startLine, endLine);
                context.addDerivedChars(display.length());
            }
            addChunk(chunks, context, unit.unitIndex(), content, start, baseEnd, display, location, baseContext);
            previousStart = start;
        }
    }

    private static void chunkTable(SourceUnit unit, ContentBlock block, int blockStart, int blockEnd,
                                   String baseContext, ParseContext context, List<DocumentChunk> chunks) {
        String text = unit.text();
        List<List<String>> rows = block.rows();
        ParseLimits.ChunkLimits limits = context.limits().chunk();
        int maxChars = limits.maxChars();
        String header = ParserSupport.renderTableRow(rows.get(0));
        int rowCount = rows.size();

        int[] rowStarts = new int[rowCount];
        int[] rowEnds = new int[rowCount];
        int position = blockStart;
        for (int i = 0; i < rowCount; i++) {
            rowStarts[i] = position;
            position += ParserSupport.renderTableRow(rows.get(i)).length();
            rowEnds[i] = position;
            if (i < rowCount - 1) {
                position++;
            }
        }
        if (blockEnd - blockStart <= maxChars) {
            addTableChunk(chunks, context, unit, blockStart, blockEnd, 1, rowCount, baseContext);
            return;
        }
        if (rowCount == 1) {
            addOversizedRowChunks(chunks, context, unit, text, rowStarts[0], rowEnds[0], 0, limits, baseContext);
            return;
        }
        if (header.length() > maxChars) {
            chunkGenericRange(unit, baseContext, null, context, chunks, blockStart, blockEnd);
            return;
        }
        int nextDataRow;
        if (rowEnds[1] - rowStarts[0] <= maxChars) {
            int lastIncluded = 1;
            while (lastIncluded + 1 < rowCount && rowEnds[lastIncluded + 1] - rowStarts[0] <= maxChars) {
                lastIncluded++;
            }
            addTableChunk(chunks, context, unit, rowStarts[0], rowEnds[lastIncluded], 1, lastIncluded + 1,
                    baseContext);
            nextDataRow = lastIncluded + 1;
        } else {
            addTableChunk(chunks, context, unit, rowStarts[0], rowEnds[0], 1, 1, baseContext);
            nextDataRow = 1;
        }
        String continuationContext = combinedContext(baseContext, header);
        if (!continuationContext.isEmpty() && !continuationContext.equals(baseContext)) {
            context.addDerivedChars(continuationContext.length());
        }
        while (nextDataRow < rowCount) {
            context.checkDeadline();
            int i = nextDataRow;
            if (rowEnds[i] - rowStarts[i] > maxChars) {
                addOversizedRowChunks(chunks, context, unit, text, rowStarts[i], rowEnds[i], i,
                        limits, continuationContext);
                nextDataRow++;
                continue;
            }
            int endRow = i;
            while (endRow + 1 < rowCount && rowEnds[endRow + 1] - rowStarts[i] <= maxChars) {
                endRow++;
            }
            addTableChunk(chunks, context, unit, rowStarts[i], rowEnds[endRow], i + 1, endRow + 1,
                    continuationContext);
            nextDataRow = endRow + 1;
        }
    }

    private static void addOversizedRowChunks(List<DocumentChunk> chunks, ParseContext context, SourceUnit unit,
                                              String text, int rowStartOffset, int rowEndOffset, int rowIndex,
                                              ParseLimits.ChunkLimits limits, String prefix) {
        List<int[]> ranges = packRange(text, rowStartOffset, rowEndOffset, limits, context);
        int previousStart = -1;
        for (int j = 0; j < ranges.size(); j++) {
            context.checkDeadline();
            int baseStart = ranges.get(j)[0];
            int baseEnd = ranges.get(j)[1];
            int start = j == 0 ? baseStart : overlapStart(text, baseStart, baseEnd, previousStart, limits);
            String content = text.substring(start, baseEnd);
            if (content.isBlank()) {
                continue;
            }
            addTableChunk(chunks, context, unit, start, baseEnd, rowIndex + 1, rowIndex + 1, prefix);
            previousStart = start;
        }
    }

    private static void addTableChunk(List<DocumentChunk> chunks, ParseContext context, SourceUnit unit,
                                      int start, int end, int rowStart, int rowEnd, String prefix) {
        String content = unit.text().substring(start, end);
        if (content.isBlank()) {
            return;
        }
        SourceLocation location = unit.location().withRows(rowStart, rowEnd);
        String display = unit.displayLocation() + ParserSupport.TITLE_SEPARATOR
                + rowRangeText(rowStart, rowEnd);
        context.addDerivedChars(display.length());
        addChunk(chunks, context, unit.unitIndex(), content, start, end, display, location, prefix);
    }

    private static String rowRangeText(int rowStart, int rowEnd) {
        return rowStart == rowEnd
                ? "第 " + rowStart + " 行"
                : "第 " + rowStart + "–" + rowEnd + " 行";
    }

    /**
     * 将窗口内文本按自然边界切成不超过上限的块区间（不含重叠），短块合并到相邻块。
     */
    private static List<int[]> packRange(String text, int windowStart, int windowEnd,
                                         ParseLimits.ChunkLimits limits, ParseContext context) {
        if (windowEnd - windowStart <= limits.maxChars()) {
            List<int[]> single = new ArrayList<>(1);
            single.add(new int[]{windowStart, windowEnd});
            return single;
        }
        List<int[]> pieces = new ArrayList<>();
        collectPieces(text, windowStart, windowEnd, 0, limits, pieces, context);
        return packPieces(pieces, limits);
    }

    private static void collectPieces(String text, int start, int end, int level,
                                      ParseLimits.ChunkLimits limits, List<int[]> out, ParseContext context) {
        if (start >= end) {
            return;
        }
        if (end - start <= limits.maxChars()) {
            out.add(new int[]{start, end});
            return;
        }
        if (level >= 3) {
            splitHard(text, start, end, limits.maxChars(), out, context);
            return;
        }
        List<int[]> parts = splitAtBoundary(text, start, end, level);
        if (parts.size() <= 1) {
            collectPieces(text, start, end, level + 1, limits, out, context);
            return;
        }
        for (int[] part : parts) {
            context.checkDeadline();
            collectPieces(text, part[0], part[1], level + 1, limits, out, context);
        }
    }

    private static List<int[]> splitAtBoundary(String text, int start, int end, int level) {
        List<int[]> parts = new ArrayList<>();
        int segmentStart = start;
        int i = start;
        while (i < end) {
            char c = text.charAt(i);
            boolean boundary = switch (level) {
                case 0 -> c == '\n';
                case 1 -> isSentenceBoundary(text, i, end);
                default -> isSecondaryBoundary(c);
            };
            if (!boundary) {
                i++;
                continue;
            }
            i++;
            if (level == 0) {
                while (i < end && text.charAt(i) == '\n') {
                    i++;
                }
            } else {
                while (i < end && (isBoundaryAtLevel(text, i, end, level) || isClosingPunctuation(text.charAt(i)))) {
                    i++;
                }
            }
            parts.add(new int[]{segmentStart, i});
            segmentStart = i;
        }
        if (segmentStart < end) {
            parts.add(new int[]{segmentStart, end});
        }
        if (parts.isEmpty()) {
            parts.add(new int[]{start, end});
        }
        return parts;
    }

    private static boolean isSentenceBoundary(String text, int index, int end) {
        char c = text.charAt(index);
        if (c == '。' || c == '！' || c == '？' || c == '；'
                || c == '!' || c == '?' || c == ';') {
            return true;
        }
        if (c == '.') {
            boolean digitBefore = index > 0 && Character.isDigit(text.charAt(index - 1));
            boolean digitAfter = index + 1 < end && Character.isDigit(text.charAt(index + 1));
            return !(digitBefore && digitAfter);
        }
        return false;
    }

    private static boolean isBoundaryAtLevel(String text, int index, int end, int level) {
        return level == 1 ? isSentenceBoundary(text, index, end) : isSecondaryBoundary(text.charAt(index));
    }

    private static boolean isSecondaryBoundary(char c) {
        return c == '，' || c == ',' || c == '、' || c == '：' || c == ':';
    }

    private static boolean isClosingPunctuation(char c) {
        return "”’」』）)》】〉\"'".indexOf(c) >= 0;
    }

    private static void splitHard(String text, int start, int end, int maxChars, List<int[]> out,
                                  ParseContext context) {
        int i = start;
        while (i < end) {
            context.checkDeadline();
            int limit = (int) Math.min((long) end, (long) i + maxChars);
            int cursor = i;
            int chunkEnd = i;
            while (cursor < end && cursor < limit) {
                int next = scanGrapheme(text, cursor, end, limit);
                if (next < 0) {
                    if (cursor == i) {
                        chunkEnd = codepointSafeEnd(text, i, end, maxChars);
                    }
                    break;
                }
                cursor = next;
                chunkEnd = cursor;
            }
            if (chunkEnd <= i) {
                chunkEnd = codepointSafeEnd(text, i, end, maxChars);
            }
            out.add(new int[]{i, chunkEnd});
            i = chunkEnd;
        }
    }

    /**
     * 在给定字符预算内扫描一个字素簇；若簇延伸超出预算则返回 -1，避免扫描超长组合序列的剩余全文。
     */
    private static int scanGrapheme(String text, int index, int end, int limit) {
        if (index >= end) {
            return end;
        }
        int cursor = index;
        int codePoint = text.codePointAt(cursor);
        cursor += Character.charCount(codePoint);
        if (cursor > limit) {
            return -1;
        }
        while (cursor < end) {
            int next = text.codePointAt(cursor);
            int nextLength = Character.charCount(next);
            int type = Character.getType(next);
            boolean mark = type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK;
            boolean zwj = next == 0x200D;
            if (!mark && !zwj) {
                break;
            }
            if (cursor + nextLength > limit) {
                return -1;
            }
            cursor += nextLength;
            if (zwj && cursor < end) {
                int joined = text.codePointAt(cursor);
                int joinedLength = Character.charCount(joined);
                if (cursor + joinedLength > limit) {
                    return -1;
                }
                cursor += joinedLength;
            }
        }
        return cursor;
    }

    private static int codepointSafeEnd(String text, int start, int end, int maxChars) {
        int limit = (int) Math.min((long) end, (long) start + maxChars);
        if (limit < end && limit > start
                && Character.isHighSurrogate(text.charAt(limit - 1))
                && Character.isLowSurrogate(text.charAt(limit))) {
            limit--;
        }
        if (limit <= start) {
            limit = Math.min(end, start + 1);
        }
        return limit;
    }

    private static List<int[]> packPieces(List<int[]> pieces, ParseLimits.ChunkLimits limits) {
        List<int[]> ranges = new ArrayList<>();
        int currentStart = -1;
        int currentEnd = -1;
        for (int[] piece : pieces) {
            if (currentStart < 0) {
                currentStart = piece[0];
                currentEnd = piece[1];
                continue;
            }
            boolean reachedTarget = currentEnd - currentStart >= limits.targetChars();
            boolean wouldOverflow = piece[1] - currentStart > limits.maxChars();
            if (reachedTarget || wouldOverflow) {
                ranges.add(new int[]{currentStart, currentEnd});
                currentStart = piece[0];
                currentEnd = piece[1];
            } else {
                currentEnd = piece[1];
            }
        }
        if (currentStart >= 0) {
            ranges.add(new int[]{currentStart, currentEnd});
        }
        return mergeShortRanges(ranges, limits);
    }

    private static List<int[]> mergeShortRanges(List<int[]> ranges, ParseLimits.ChunkLimits limits) {
        if (limits.shortMergeChars() <= 0 || ranges.size() <= 1) {
            return ranges;
        }
        boolean changed = true;
        while (changed) {
            changed = false;
            for (int i = 0; i < ranges.size(); i++) {
                int[] current = ranges.get(i);
                int length = current[1] - current[0];
                if (length > limits.shortMergeChars()) {
                    continue;
                }
                if (i > 0) {
                    int[] previous = ranges.get(i - 1);
                    if (current[1] - previous[0] <= limits.maxChars()) {
                        previous[1] = current[1];
                        ranges.remove(i);
                        changed = true;
                        break;
                    }
                }
                if (i + 1 < ranges.size()) {
                    int[] next = ranges.get(i + 1);
                    if (next[1] - current[0] <= limits.maxChars()) {
                        next[0] = current[0];
                        ranges.remove(i);
                        changed = true;
                        break;
                    }
                }
            }
        }
        return ranges;
    }

    private static int overlapStart(String text, int baseStart, int baseEnd, int previousStart,
                                    ParseLimits.ChunkLimits limits) {
        int start = Math.max(baseStart - limits.overlapChars(), baseEnd - limits.maxChars());
        start = Math.max(0, start);
        if (previousStart >= 0) {
            start = Math.max(start, previousStart + 1);
        }
        if (start < baseStart) {
            if (Character.isLowSurrogate(text.charAt(start)) && start > 0
                    && Character.isHighSurrogate(text.charAt(start - 1))) {
                start++;
            }
            if (start > baseStart) {
                start = baseStart;
            }
        }
        return start;
    }

    private static void addChunk(List<DocumentChunk> chunks, ParseContext context, int unitIndex, String content,
                                 int start, int end, String display, SourceLocation location, String prefix) {
        if (chunks.size() >= context.limits().maxChunks()) {
            throw ParserSupport.failure(ParseFailureCode.LIMIT_EXCEEDED, "切片数量超过上限");
        }
        chunks.add(new DocumentChunk(chunks.size(), unitIndex, content, start, end, display, location, prefix));
    }

    private static String baseContext(SourceLocation location, ContextCache cache) {
        List<String> headingPath = location.headingPath();
        String path;
        if (headingPath.isEmpty()) {
            path = "";
        } else if (headingPath == cache.headingPath) {
            path = cache.joinedPath;
        } else {
            path = ParserSupport.joinPath(headingPath);
            cache.headingPath = headingPath;
            cache.joinedPath = path;
        }
        if (!path.isEmpty()) {
            return path;
        }
        if (location.slideTitle() != null && !location.slideTitle().isBlank()) {
            return location.slideTitle().strip();
        }
        return "";
    }

    private static final class ContextCache {
        List<String> headingPath;
        String joinedPath = "";
    }

    private static String combinedContext(String baseContext, String header) {
        if (header == null || header.isBlank()) {
            return baseContext;
        }
        if (baseContext == null || baseContext.isEmpty()) {
            return header;
        }
        return baseContext + "\n" + header;
    }
}
