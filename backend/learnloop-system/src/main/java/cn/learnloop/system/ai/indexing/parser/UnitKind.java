package cn.learnloop.system.ai.indexing.parser;

/**
 * 原文单元的定位粒度：页、幻灯片、段落、代码块、表格或逻辑区块。
 */
public enum UnitKind {

    PAGE,
    SLIDE,
    SECTION,
    PARAGRAPH,
    CODE,
    TABLE,
    BLOCK
}
