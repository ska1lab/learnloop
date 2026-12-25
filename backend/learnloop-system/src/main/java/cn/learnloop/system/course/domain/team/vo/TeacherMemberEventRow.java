package cn.learnloop.system.course.domain.team.vo;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程成员变更事件查询内部行对象（仅最小业务字段，不含平台安全审计详情）。
 */
@Data
public class TeacherMemberEventRow {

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
