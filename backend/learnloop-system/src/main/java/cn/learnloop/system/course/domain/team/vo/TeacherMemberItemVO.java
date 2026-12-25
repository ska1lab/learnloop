package cn.learnloop.system.course.domain.team.vo;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * 教师团队成员分页条目视图（不含联系方式、备注或其他课程信息）。
 */
@Data
public class TeacherMemberItemVO {

    private String userId;

    private String username;

    private String realName;

    private String college;

    private String professionalTitle;

    /** ENABLED / DISABLED */
    private String userStatus;

    /** TEACHER */
    private String memberRole;

    /** ACTIVE / LEFT / REMOVED */
    private String memberStatus;

    @JsonProperty("isOwner")
    private boolean owner;

    /** UTC ISO-8601 */
    private String joinedAt;

    /** UTC ISO-8601 */
    private String endedAt;

    private String joinSource;
}
