package cn.learnloop.system.ai.indexing.parser;

/**
 * 解析输入：调用方已授权的私有原件字节与原始文件名。
 * 解析器不接收文件路径或 URL，不自行读取磁盘或网络。
 */
public record ParseInput(String fileName, byte[] content) {

    public static ParseInput of(String fileName, byte[] content) {
        return new ParseInput(fileName, content);
    }
}
