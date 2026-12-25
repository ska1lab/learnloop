package cn.learnloop.system.course.domain.entity;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 课程邀请码表 {@code course_invitation}（每门课程最多一条当前记录，不存明文）。
 */
@Data
public class CourseInvitation {

    private Long courseId;

    @lombok.ToString.Exclude
    private String codeVerifier;

    private String codeHint;

    private String state;

    private LocalDateTime expiresAt;

    private Long issuedBy;

    private LocalDateTime issuedAt;

    private Integer version;

    private LocalDateTime updateTime;
}
