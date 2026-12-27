package cn.learnloop.system.course.domain.analytics;

import cn.learnloop.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 教师任务分析分页筛选参数。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AnalyticsTaskPageQueryBO extends PageParam {

    /** REQUIRED / OPTIONAL（可选） */
    private String requirement;

    private String keyword;
}
