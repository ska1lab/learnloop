package cn.learnloop.system.course.domain.team.vo;

import lombok.Data;

/**
 * 课程成员变更记录条目视图（对齐 GET /api/web/courses/{courseId}/member-events，不含 IP/会话/平台审计详情）。
 */
@Data
public class TeacherMemberEventItemVO {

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

    /** UTC ISO-8601 */
    private String occurredAt;
}
