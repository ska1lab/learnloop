package cn.learnloop.system.ai.indexing.parser;

/**
 * 解析成功但需要上层展示或参与的告警。告警不改变索引状态语义，也不包含资料正文。
 */
public enum ParseWarningCode {

    PDF_PARTIAL_TEXT_COVERAGE,
    PPTX_HIDDEN_SLIDES_EXCLUDED,
    PPTX_NOTES_EXCLUDED
}
