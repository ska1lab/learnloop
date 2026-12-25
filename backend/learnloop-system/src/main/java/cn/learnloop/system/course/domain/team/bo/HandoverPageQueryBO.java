package cn.learnloop.system.course.domain.team.bo;

import cn.learnloop.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 独立管理员待异常交接课程分页查询参数。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class HandoverPageQueryBO extends PageParam {

    /** 可选：课程编号、课程名、教学班或原负责人工号/姓名 */
    private String keyword;
}
