package cn.learnloop.system.ai.monitoring.domain.vo;

import lombok.Data;

/**
 * 待重建/索引异常课程的最小标识信息（不含资料名、正文或教学内容）。
 */
@Data
public class AiCourseRebuildOverviewVO {

    private String courseId;
    private String courseNo;
    private String courseStatus;
    private String indexState;
    private String requiredSpaceId;
    private long totalTargets;
    private long pendingTargets;
    private long readyTargets;
    private long failedTargets;
    private long excludedTargets;
    private long activeJobCount;
}
