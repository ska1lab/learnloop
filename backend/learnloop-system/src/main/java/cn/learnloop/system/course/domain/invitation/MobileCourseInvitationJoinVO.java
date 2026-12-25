package cn.learnloop.system.course.domain.invitation;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Mobile 学生凭邀请码确认加入课程成功响应。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MobileCourseInvitationJoinVO {

    private String courseId;

    private String courseName;

    private String className;
}
