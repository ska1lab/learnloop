package cn.learnloop.system.ai.indexing.parser;

import java.util.Objects;

/**
 * 解析阶段的 Office 隐藏内容信号。只暴露计数与状态，不包含隐藏页或备注原文。
 */
public record OfficeSignals(
        int hiddenSlideCount,
        int slidesWithNotesCount,
        DetectionStatus detectionStatus
) {

    public OfficeSignals {
        if (hiddenSlideCount < 0 || slidesWithNotesCount < 0) {
            throw new IllegalArgumentException("Office 信号计数不能为负");
        }
        Objects.requireNonNull(detectionStatus, "detectionStatus");
    }

    public static OfficeSignals notApplicable() {
        return new OfficeSignals(0, 0, DetectionStatus.NOT_APPLICABLE);
    }
}
