package cn.learnloop.system.course.domain.invitation;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * Mobile 学生预览课程邀请码最少信息响应（不返回 courseId、简介、成员数或教学内容）。
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class MobileCourseInvitationPreviewVO {

    private String courseName;

    private String className;

    private Integer academicYear;

    private String term;

    private String ownerName;
}
