package cn.learnloop.system.course.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 课程成员变更事件表 {@code course_member_event}。
 */
@Data
@TableName("course_member_event")
public class CourseMemberEvent implements Serializable {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private Long userId;

    private Long actorUserId;

    private String operationId;

    private String eventType;

    private String beforeStatus;

    private String afterStatus;

    private String source;

    private String reason;

    private LocalDateTime occurredAt;
}
