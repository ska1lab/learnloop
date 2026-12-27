package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.time.LocalDateTime;
import cn.learnloop.system.course.domain.entity.CourseTaskKnowledgePoint;
import cn.learnloop.system.course.domain.entity.KnowledgePoint;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 一次学情统计所需的统一只读数据集：LIVE 由当前表读取，快照由 JSONB 还原。
 * <p>所有视图（教师五视图、H5 本人视图、后续趋势/关注/导出）只从同一数据集计算，
 * 快照读取不访问当前成员/任务/知识点名称，也不重算资格。</p>
 */
@Data
public class AnalyticsDataset {

    private String source;

    private String metricVersion;

    /** 统计时点：LIVE 为请求时点；ARCHIVE 为归档时点；UPGRADE_BASELINE 为实际采集时点 */
    private LocalDateTime asOf;

    private LocalDateTime archivedAt;

    private LocalDateTime capturedAt;

    private Long snapshotId;

    private Integer sequenceNo;

    private AnalyticsSnapshotSummary summary;

    private List<AnalyticsTaskRow> tasks = new ArrayList<>();

    private List<AnalyticsStudentRow> currentStudents = new ArrayList<>();

    private List<AnalyticsStudentRow> historicalStudents = new ArrayList<>();

    private List<AnalyticsPairRow> currentPairs = new ArrayList<>();

    private List<AnalyticsPairRow> recordedPairs = new ArrayList<>();

    private List<AnalyticsRecordedCountRow> recordedCounts = new ArrayList<>();

    /** 知识点完整路径/关联计数/完成率；LIVE 由当前目录计算，快照直接读取冻结值 */
    private List<CourseAnalyticsKnowledgeListVO.Item> knowledgeItems = new ArrayList<>();

    /** 仅 LIVE：本人知识点进度计算所需的原始目录与关联事实 */
    private List<KnowledgePoint> rawKnowledgePoints = new ArrayList<>();

    private List<CourseTaskKnowledgePoint> rawKnowledgeLinks = new ArrayList<>();

    /** 快照：按学生冻结的本人知识点进度，供 H5 归档读取 */
    private Map<Long, List<MobileCourseAnalyticsVO.KnowledgeProgress>> mobileKnowledgeByStudent = new HashMap<>();

    public AnalyticsMetaVO meta() {
        String asOfText = cn.learnloop.system.course.service.analytics.AnalyticsCalculator.formatUtc(asOf);
        if (AnalyticsMetaVO.SOURCE_LIVE.equals(source)) {
            return AnalyticsMetaVO.live(asOfText, metricVersion);
        }
        return AnalyticsMetaVO.snapshot(
                source,
                asOfText,
                metricVersion,
                snapshotId == null ? null : String.valueOf(snapshotId),
                archivedAt == null ? null : cn.learnloop.system.course.service.analytics.AnalyticsCalculator.formatUtc(archivedAt),
                capturedAt == null ? null : cn.learnloop.system.course.service.analytics.AnalyticsCalculator.formatUtc(capturedAt),
                sequenceNo
        );
    }
}
