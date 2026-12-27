package cn.learnloop.system.ai.indexing.parser;

import java.util.ArrayList;
import java.util.List;

/**
 * 组合单元文本与内容块，并计算块在单元文本中的精确偏移。
 */
final class UnitBuilder {

    private final StringBuilder text = new StringBuilder();
    private final List<ContentBlock> blocks = new ArrayList<>();

    void addText(BlockType type, String blockText, Integer lineStart, Integer lineEnd) {
        addBlock(type, blockText, List.of(), null, lineStart, lineEnd);
    }

    void addCode(String blockText, String language, Integer lineStart, Integer lineEnd) {
        addBlock(BlockType.CODE, blockText, List.of(), language, lineStart, lineEnd);
    }

    void addTable(String blockText, List<List<String>> rows, Integer lineStart, Integer lineEnd) {
        addBlock(BlockType.TABLE, blockText, rows, null, lineStart, lineEnd);
    }

    void addBlock(BlockType type, String blockText, List<List<String>> rows, String language,
                  Integer lineStart, Integer lineEnd) {
        if (blockText == null || blockText.isEmpty()) {
            return;
        }
        if (!blocks.isEmpty()) {
            text.append('\n');
        }
        int start = text.length();
        text.append(blockText);
        int end = text.length();
        blocks.add(new ContentBlock(type, blockText, start, end, rows, language, lineStart, lineEnd));
    }

    boolean isEmpty() {
        return text.length() == 0;
    }

    int length() {
        return text.length();
    }

    String text() {
        return text.toString();
    }

    List<ContentBlock> blocks() {
        return List.copyOf(blocks);
    }
}
