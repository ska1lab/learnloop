package cn.learnloop.system.course.domain.team.vo;

import lombok.Data;

/**
 * 精确工号匹配教师核对结果（最小必要字段）。
 */
@Data
public class TeacherLookupVO {

    private String userId;

    private String username;

    private String realName;

    private String college;

    private String professionalTitle;

    /** TEACHER */
    private String memberRole;

    /** null / LEFT / REMOVED（ACTIVE 时返回 200101 错误码） */
    private String currentMemberStatus;

    /** 仅 STUDENT 且 REMOVED 时为 true，教师场景恒为 false */
    private boolean requiresRestoreConfirm;
}
