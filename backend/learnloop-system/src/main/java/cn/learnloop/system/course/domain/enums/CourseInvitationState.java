package cn.learnloop.system.course.domain.enums;

/**
 * 课程邀请码状态（数据库仅存 {@code OPEN} / {@code CLOSED}，{@code EXPIRED} 为服务端时钟派生展示态）。
 */
public enum CourseInvitationState {
    OPEN,
    CLOSED,
    EXPIRED
}
