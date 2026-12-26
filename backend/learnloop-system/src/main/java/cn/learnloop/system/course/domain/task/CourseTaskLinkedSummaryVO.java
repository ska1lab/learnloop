package cn.learnloop.system.course.domain.task;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 知识点详情页展示的只读关联任务摘要（不含学生隐私数据）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class CourseTaskLinkedSummaryVO {

    private String id;

    private String title;

    /** DRAFT / PUBLISHED / WITHDRAWN */
    private String status;

    /** REQUIRED / OPTIONAL */
    private String requirement;
}
