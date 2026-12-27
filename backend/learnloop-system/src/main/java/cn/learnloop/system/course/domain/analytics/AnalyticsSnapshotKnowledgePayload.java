package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

/**
 * 快照明细 KNOWLEDGE_POINT 维度载荷：冻结知识点视图项与目录顺序。
 */
@Data
public class AnalyticsSnapshotKnowledgePayload {

    private CourseAnalyticsKnowledgeListVO.Item item;

    private int orderIndex;
}
