package cn.learnloop.system.course.domain.team.vo;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 正常转让课程负责人结果视图。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CourseTransferResultVO {

    private String courseId;

    private String courseNo;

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
