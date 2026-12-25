package cn.learnloop.system.course.domain.team.bo;

import cn.learnloop.common.pojo.PageParam;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 课程成员变更记录分页查询参数。
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class TeacherMemberEventPageQueryBO extends PageParam {

    /** 可选：TEACHER / STUDENT */
    private String memberRole;

    /** 可选：事件类型枚举值 */
    private String eventType;
}
