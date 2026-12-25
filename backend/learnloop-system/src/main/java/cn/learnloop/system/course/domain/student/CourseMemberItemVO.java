package cn.learnloop.system.course.domain.student;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 课程成员分页项视图（严格最小必要字段，不含联系方式、备注、安全详情及其他课程）。
 */
@Data
public class CourseMemberItemVO {

    private String userId;

    private String username;

    private String realName;

    private String college;

    /** ENABLED / DISABLED */
    private String userStatus;

    /** TEACHER / STUDENT */
    private String memberRole;

    /** ACTIVE / LEFT / REMOVED */
    private String memberStatus;

    @JsonProperty("isOwner")
    private boolean isOwner;

    private String joinedAt;

    private String endedAt;

    private String joinSource;

    private String professionalTitle;

    private String major;

    private String grade;

    private String className;
}
