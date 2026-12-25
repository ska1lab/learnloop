package cn.learnloop.system.course.domain.entity;

import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * 课程成员表 {@code course_member}（联合主键 {@code course_id, user_id}）。
 */
@Data
@TableName("course_member")
public class CourseMember implements Serializable {

    private Long courseId;

    private Long userId;

    /** TEACHER / STUDENT */
    private String memberRole;

    /** ACTIVE / LEFT / REMOVED */
    private String memberStatus;

    private LocalDateTime joinedAt;

    private LocalDateTime endedAt;

    private String joinSource;
}
