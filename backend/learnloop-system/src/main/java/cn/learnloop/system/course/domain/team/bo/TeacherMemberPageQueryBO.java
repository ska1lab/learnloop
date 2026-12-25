package cn.learnloop.system.course.domain.team.bo;

import cn.learnloop.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 教师团队成员分页查询参数。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class TeacherMemberPageQueryBO extends PageParam {

    /** 可选：ACTIVE / LEFT / REMOVED */
    private String memberStatus;

    /** 可选：本课程内按姓名或工号关键词筛选 */
    private String keyword;
}
