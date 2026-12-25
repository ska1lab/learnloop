package cn.learnloop.system.course.domain.student;

import lombok.Data;

/**
 * 课程成员变更记录视图（不含 IP、会话 ID 或平台管理审计详情）。
 */
@Data
public class CourseMemberEventItemVO {

    private String id;

    private String courseId;

    private String userId;

    private String username;

    private String realName;

    private String memberRole;

    private String actorUserId;

    private String actorUsername;

    private String actorRealName;

    private String operationId;

    private String eventType;

    private String beforeStatus;

    private String afterStatus;

    private String source;

    private String reason;

    private String occurredAt;
}
