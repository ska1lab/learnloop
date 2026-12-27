package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师知识点分析：章节与知识点均按同一学生任务对去重统计。
 */
@Data
public class CourseAnalyticsKnowledgeListVO {

    private AnalyticsMetaVO meta;

    private String courseId;

    private long activeStudentCount;

    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {

        private String pointId;

        private String parentId;

        /** CHAPTER / POINT */
        private String nodeType;

        private String name;

        private String fullPath;

        private int depth;

        /** ACTIVE / ARCHIVED */
        private String status;

        private long requiredTaskCount;

        private long optionalTaskCount;

        private long involvedStudentCount;

        private AnalyticsRatioVO requiredCompletion;
    }
}
