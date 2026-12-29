package cn.learnloop.system.agent.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程级 AI 总开关（{@code course_ai_setting}），无行时默认允许。
 */
@Data
public class CourseAiSetting {

    private Long courseId;

    private Boolean agentEnabled;

    private Long updatedBy;

    private LocalDateTime updatedAt;

    private Integer version;
}
