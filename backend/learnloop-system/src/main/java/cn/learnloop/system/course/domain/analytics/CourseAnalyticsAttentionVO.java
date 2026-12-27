package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.util.ArrayList;
import java.util.List;

/**
 * 教师端待关注名单（只读规则提示，不预测能力、不评价态度、不生成风险分数或自动警告）。
 * <p>每行展示命中的固定规则码、可核对数值/时间依据及相关任务；同一学生可同时命中多条规则。
 * 行按学号、用户 ID 稳定排序，不作为能力排名。</p>
 */
@Data
public class CourseAnalyticsAttentionVO {

    public static final String RULE_VERSION = "M2.4-attention-v1";

    private AnalyticsMetaVO meta;

    private String courseId;

    private String ruleVersion;

    private long activeStudentCount;

    private List<Item> items = new ArrayList<>();

    @Data
    public static class Item {

        private String userId;

        private String username;

        private String realName;

        private String className;

        /** 按固定规则顺序排列的命中规则；未命中任何规则的学生不进入名单 */
        private List<Rule> rules = new ArrayList<>();
    }

    @Data
    public static class Rule {

        /** OVERDUE_REQUIRED / MULTIPLE_OVERDUE_REQUIRED / LOW_DUE_COMPLETION / LONG_UNVIEWED_REQUIRED */
        private String code;

        private String label;

        /** 规则一/二：本人逾期未完成必做任务数 */
        private Long overdueRequiredCount;

        /** 规则三：本人应完成且已截止的必做任务分母 */
        private Long dueRequiredDenominator;

        /** 规则三：上述分母中当前已完成（按时或逾期完成）数量 */
        private Long dueCompletedCount;

        /** 规则三：展示用比例；阈值判定始终使用原始整数交叉相乘 */
        private AnalyticsRatioVO dueCompletion;

        /** 规则四：学生入课时间（UTC ISO-8601） */
        private String joinedAt;

        /** 规则四：asOf 减去 7 天整的边界时刻（UTC ISO-8601） */
        private String sevenDaysBeforeAsOf;

        private List<RelatedTask> relatedTasks = new ArrayList<>();
    }

    @Data
    public static class RelatedTask {

        private String taskId;

        private String title;

        private String taskType;

        private String priority;

        private String dueAt;

        /** 在 asOf 时是否已逾期 */
        private Boolean overdue;

        private String assignedAt;

        private String lastViewedAt;
    }
}
