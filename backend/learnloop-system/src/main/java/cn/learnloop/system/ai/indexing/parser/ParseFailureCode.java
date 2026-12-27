package cn.learnloop.system.ai.indexing.parser;

/**
 * 文档解析失败的稳定分类。上层执行器按该分类记录失败原因并拒绝发布索引，
 * 不把解析失败伪装成空文档或成功结果。
 */
public enum ParseFailureCode {

    EMPTY_INPUT,
    UNSUPPORTED_FORMAT,
    FORMAT_MISMATCH,
    FILE_TOO_LARGE,
    ENCRYPTED,
    CORRUPTED,
    MALICIOUS_PACKAGE,
    LIMIT_EXCEEDED,
    DECODE_FAILED,
    NO_EXTRACTABLE_TEXT,
    PARSE_TIMEOUT
}
