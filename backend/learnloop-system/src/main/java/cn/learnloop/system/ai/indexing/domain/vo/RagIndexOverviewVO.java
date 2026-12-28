package cn.learnloop.system.ai.indexing.domain.vo;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 课程索引进度总览（GET /api/web/courses/{courseId}/rag-index）。
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RagIndexOverviewVO {

    private String state;
    private String requiredSpaceId;
    private String requiredAt;
    private String resumedAt;
    private TargetCountsVO targetCounts;
    private List<RagRebuildTargetVO> targets;
    private List<RagIndexVersionProgressVO> versions;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class TargetCountsVO {
        private int total;
        private int pending;
        private int ready;
        private int failed;
        private int excluded;
    }
}
