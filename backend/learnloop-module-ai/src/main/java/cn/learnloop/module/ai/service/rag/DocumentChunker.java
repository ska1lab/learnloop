package cn.learnloop.module.ai.service.rag;

import java.util.ArrayList;
import java.util.List;

/**
 * 轻量文本切片器：生成带重叠窗口与位置标识的切片序列。
 */
public final class DocumentChunker {

    private DocumentChunker() {
    }

    public record TextChunk(int index, String location, String content) {
    }

    public static List<TextChunk> split(String text, int chunkSize, int overlap) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = text.trim();
        int size = Math.max(50, chunkSize);
        int step = Math.max(1, size - Math.max(0, Math.min(overlap, size / 2)));

        List<TextChunk> result = new ArrayList<>();
        int index = 0;
        for (int start = 0; start < normalized.length(); start += step) {
            int end = Math.min(normalized.length(), start + size);
            String piece = normalized.substring(start, end).trim();
            if (!piece.isEmpty()) {
                result.add(new TextChunk(index, "chunk-" + (index + 1), piece));
                index++;
            }
            if (end >= normalized.length()) {
                break;
            }
        }
        return result;
    }
}
