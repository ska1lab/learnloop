package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 快照明细 STUDENT 维度载荷：冻结学生身份、状态、入课时间与全部分配/进度/查看事实。
 * <p>currentEligible=true 的学生 pairs 为当前统计对；false 的学生 pairs 为历史已记录事实，
 * recordedTaskCount/recordedCompletedCount 与之对应。</p>
 */
@Data
public class AnalyticsSnapshotStudentPayload {

    private AnalyticsStudentRow student;

    private List<AnalyticsPairRow> pairs = new ArrayList<>();

    private Long recordedTaskCount;

    private Long recordedCompletedCount;

    /** 快照冻结时本人关联知识点进度（仅归档/基线采集时存在的当前学生） */
    private List<MobileCourseAnalyticsVO.KnowledgeProgress> mobileKnowledgePoints = new ArrayList<>();
}
