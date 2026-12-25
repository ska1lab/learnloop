package cn.learnloop.system.course.domain.enums;

/**
 * 课程成员加入来源（对应 V007 chk_course_member_join_source）。
 */
public enum CourseMemberJoinSource {
    COURSE_CREATE,
    TEACHER_ADD,
    STUDENT_SINGLE_ADD,
    STUDENT_IMPORT,
    INVITATION_CODE,
    ADMIN_HANDOVER
}
