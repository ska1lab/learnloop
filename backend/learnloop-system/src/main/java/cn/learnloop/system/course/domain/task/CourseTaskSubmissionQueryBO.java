package cn.learnloop.system.course.domain.task;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;

/**
 * 教师查看作业提交列表查询参数。
 */
@Data
public class CourseTaskSubmissionQueryBO {

    @Min(value = 1, message = "pageNo 必须为正整数")
    private Integer pageNo = 1;

    @Min(value = 1, message = "pageSize 必须为正整数")
    @Max(value = 100, message = "pageSize 不能超过 100")
    private Integer pageSize = 20;

    /** UNSUBMITTED / SUBMITTED / EVALUATED，空为全部 */
    private String status;
}
