package cn.learnloop.system.course.domain.enums;

/**
 * 课程成员变更来源（对应 V007 chk_course_member_event_source）。
 */
public enum CourseMemberEventSource {
    COURSE_CREATE,
    TEACHER_MANAGE,
    TEACHER_TRANSFER,
    ADMIN_HANDOVER,
    STUDENT_SINGLE_ADD,
    STUDENT_IMPORT,
    INVITATION_CODE,
    SELF_LEAVE,
    SYSTEM
}
