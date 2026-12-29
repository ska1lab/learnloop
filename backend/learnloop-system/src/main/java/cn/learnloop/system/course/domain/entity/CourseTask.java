package cn.learnloop.system.course.domain.entity;

import cn.learnloop.common.domain.BaseEntity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * 课程教学任务表 {@code course_task}。
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("course_task")
public class CourseTask extends BaseEntity {

    @TableId(type = IdType.AUTO)
    private Long id;

    private Long courseId;

    private String title;

    /** PREVIEW / STUDY / REVIEW / PRACTICE / OTHER */
    private String taskType;

    private String instructions;

    private String learningObjective;

    private Integer estimatedMinutes;

    /** NORMAL / IMPORTANT / URGENT */
    private String priority;

    /** REQUIRED / OPTIONAL */
    private String requirement;

    /** SELF_MARK / SUBMISSION */
    private String completionMode;

    /** UTC minute-start timestamp without time zone */
    private LocalDateTime dueAt;

    /** DRAFT / PUBLISHED / WITHDRAWN */
    private String status;

    /** MANUAL / AGENT_DRAFT */
    private String source;

    private Long createdBy;

    private Long updatedBy;

    private Long publishedBy;

    private LocalDateTime publishedAt;

    private LocalDateTime withdrawnAt;

    private Integer version;

    private String createIdempotencyKey;

    private String createRequestHash;
}
