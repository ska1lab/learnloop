package cn.learnloop.system.course.domain.invitation;

import lombok.Data;

/**
 * Web 教师查看课程邀请码状态响应（严禁包含明文 code 或 codeVerifier）。
 */
@Data
public class CourseInvitationVO {

    private String courseId;

    private String state;

    private String codeHint;

    private String expiresAt;

    private String issuedAt;

    private Integer version;

    private boolean canManage;
}
