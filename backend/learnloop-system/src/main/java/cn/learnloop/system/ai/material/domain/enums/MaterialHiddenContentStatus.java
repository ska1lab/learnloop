package cn.learnloop.system.ai.material.domain.enums;

/**
 * PPTX 隐藏内容检测结果：CLEAR 未发现隐藏页/备注；HIDDEN_DETECTED 检测到隐藏页或演讲者备注，
 * 须教师按版本确认后才能全课开放；INDETERMINATE 检测不可靠，永不对学生开放。
 */
public enum MaterialHiddenContentStatus {
    CLEAR,
    HIDDEN_DETECTED,
    INDETERMINATE
}
