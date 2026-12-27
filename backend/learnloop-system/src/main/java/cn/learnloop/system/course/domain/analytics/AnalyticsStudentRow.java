package cn.learnloop.system.course.domain.analytics;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 当前/历史学生列表与明细目标行。
 */
@Data
public class AnalyticsStudentRow {

    private Long userId;

    private String username;

    private String realName;

    private String className;

    private String memberRole;

    private String memberStatus;

    private String accountStatus;

    private Boolean currentEligible;

    private LocalDateTime joinedAt;
}
