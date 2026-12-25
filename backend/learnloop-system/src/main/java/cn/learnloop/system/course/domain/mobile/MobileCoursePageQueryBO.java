package cn.learnloop.system.course.domain.mobile;

import cn.learnloop.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * Mobile 学生端课程列表分页参数（GET /api/mobile/courses）。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MobileCoursePageQueryBO extends PageParam {

    /** 可选：ONGOING / ARCHIVED；筹备中课程对学生不可见 */
    private String status;
}
