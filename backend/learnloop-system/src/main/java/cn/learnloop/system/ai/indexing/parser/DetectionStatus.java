package cn.learnloop.system.ai.indexing.parser;

/**
 * PPTX 隐藏页/备注检测状态。HIDDEN_CONTENT_EXCLUDED 表示已识别并从证据与预览中排除，不代表上传校验已通过。
 */
public enum DetectionStatus {

    NOT_APPLICABLE,
    CLEAN,
    HIDDEN_CONTENT_EXCLUDED
}
