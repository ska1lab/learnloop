package cn.learnloop.system.course.domain.enums;

/**
 * 课程成员变更事件类型（对应 V007 chk_course_member_event_type）。
 */
public enum CourseMemberEventType {
    COURSE_OWNER_INIT,
    TEACHER_ADDED,
    TEACHER_REMOVED,
    TEACHER_LEFT,
    OWNER_TRANSFERRED_OUT,
    OWNER_TRANSFERRED_IN,
    OWNER_HANDOVER_OUT,
    OWNER_HANDOVER_IN,
    STUDENT_ADDED,
    STUDENT_IMPORTED,
    STUDENT_JOINED_BY_CODE,
    STUDENT_RESTORED,
    STUDENT_LEFT,
    STUDENT_REMOVED
}
