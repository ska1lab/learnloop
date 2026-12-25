package cn.learnloop.system.course.domain.student;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程成员变更事件分页查询内部投影行。
 */
@Data
public class CourseMemberEventQueryRow {

    private Long id;

    private Long courseId;

    private Long userId;

    private String username;

    private String realName;

    private String memberRole;

    private Long actorUserId;

    private String actorUsername;

    private String actorRealName;

    private String operationId;

    private String eventType;

    private String beforeStatus;

    private String afterStatus;

    private String source;

    private String reason;

    private LocalDateTime occurredAt;
}
