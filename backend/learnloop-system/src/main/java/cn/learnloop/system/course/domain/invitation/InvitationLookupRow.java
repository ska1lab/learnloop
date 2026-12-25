package cn.learnloop.system.course.domain.invitation;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 通过邀请码校验值联表查询课程与负责人的内部投影。
 */
@Data
public class InvitationLookupRow {

    private Long courseId;

    private Integer version;

    private String courseName;

    private String className;

    private Integer academicYear;

    private String term;

    private String courseStatus;

    private Boolean courseDeleted;

    private String ownerRealName;

    private String invitationState;

    private LocalDateTime expiresAt;

}
