package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师学生分析分页视图；当前有效学生与历史学生严格分开查询与计数。
 */
@Data
public class CourseAnalyticsStudentPageVO {

    private AnalyticsMetaVO meta;

    private String scope;

    private long total;

    private int pageNo;

    private int pageSize;

    /** 当前有效学生总数（不含历史学生） */
    private long activeStudentCount;

    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {

        private String userId;

        private String username;

        private String realName;

        private String className;

        private String memberStatus;

        private String accountStatus;

        private boolean includedInCurrentStats;

        /** 当前有效学生返回；历史学生为 null */
        private AnalyticsRatioVO requiredCompletion;

        /** 当前有效学生返回 */
        private Long overdueIncompleteCount;

        /** 当前有效学生返回：选做分配数与完成数，仅单列 */
        private Long optionalAssignedCount;

        private Long optionalCompletedCount;

        /** 当前有效学生返回：被排除出必做统计的历史补学分配数 */
        private Long historicalAssignedCount;

        /** 历史学生返回：已记录在已发布任务上的分配数与完成数，不代表当前统计 */
        private Long recordedTaskCount;

        private Long recordedCompletedCount;
    }
}
