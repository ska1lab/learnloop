package cn.learnloop.system.course.domain.team.vo;

import lombok.Data;

/**
 * 精确工号匹配教师账号查询行（内部使用，不直接暴露给接口）。
 */
@Data
public class TeacherAccountLookupRow {

    private Long userId;

    private String username;

    private String realName;

    private String college;

    private String professionalTitle;

    private String userType;

    private String userStatus;

    private Boolean deleted;
}
