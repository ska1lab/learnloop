package cn.learnloop.system.ai.indexing.parser;

/**
 * 文档解析失败。消息只包含安全的中文说明，不包含资料正文、原始异常消息或内部路径。
 */
public class MaterialParseException extends RuntimeException {

    private final ParseFailureCode failureCode;

    public MaterialParseException(ParseFailureCode failureCode, String message) {
        super(message);
        this.failureCode = failureCode;
    }

    public ParseFailureCode failureCode() {
        return failureCode;
    }
}
