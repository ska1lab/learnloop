package cn.learnloop.system.ai.indexing.parser;

/**
 * 结构化内容块类型白名单。预览与切片只使用这些类型，不输出 HTML 片段类型。
 */
public enum BlockType {

    HEADING,
    PARAGRAPH,
    TABLE,
    CODE,
    LIST_ITEM,
    PLAIN_TEXT
}
