package cn.learnloop.system.ai.indexing.parser;

/**
 * 单一格式解析器。实现不访问数据库、网络或模型，只处理传入的私有字节。
 */
interface FormatParser {

    ParseDraft parse(byte[] content, ParseContext context);
}
