package cn.learnloop.system.course.domain.vo;

import lombok.Data;

/**
 * 教师工作台课程状态聚合行。
 */
@Data
public class CourseStatusCountRow {

    private String status;

    private long cnt;
}
