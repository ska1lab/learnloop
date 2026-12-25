package cn.learnloop.system.course.domain.team.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 独立管理员异常交接执行结果视图（最小必要字段）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CourseHandoverResultVO {

    private String courseId;

    private String courseNo;

    /** 交接前后保持不变（含 ARCHIVED） */
    private String status;

    private String previousOwnerUserId;

    private String newOwnerUserId;

    private String newOwnerUsername;

    private String newOwnerRealName;

    private Integer version;

    private String operationId;

    /** UTC ISO-8601 */
    private String occurredAt;
}
