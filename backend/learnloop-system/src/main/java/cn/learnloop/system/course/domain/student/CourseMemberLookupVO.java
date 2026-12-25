package cn.learnloop.system.course.domain.student;

import lombok.Data;

/**
 * 精确匹配待添加成员的最小核对字段视图。
 */
@Data
public class CourseMemberLookupVO {

    private String userId;

    private String username;

    private String realName;

    private String college;

    private String major;

    private String grade;

    private String className;

    private String professionalTitle;

    /** TEACHER / STUDENT */
    private String memberRole;

    /** null 表示从未加入；LEFT / REMOVED 表示历史成员 */
    private String currentMemberStatus;

    /** 仅 STUDENT 且 currentMemberStatus == REMOVED 时为 true */
    private boolean requiresRestoreConfirm;
}
