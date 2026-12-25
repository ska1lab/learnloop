package cn.learnloop.system.course.service.invitation;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.invitation.CourseInvitationIssuedVO;
import cn.learnloop.system.course.domain.invitation.CourseInvitationVO;
import cn.learnloop.system.course.domain.invitation.MobileCourseInvitationJoinVO;
import cn.learnloop.system.course.domain.invitation.MobileCourseInvitationPreviewVO;
import cn.learnloop.system.course.domain.invitation.MobileInvitationCodeBO;
import cn.learnloop.system.course.domain.invitation.OpenCourseInvitationBO;
import cn.learnloop.system.course.domain.invitation.ResetCourseInvitationBO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 课程邀请码管理（Web 教师）与预览/入课（Mobile 学生）服务契约。
 */
public interface ICourseInvitationService {

    CourseInvitationVO getInvitation(LoginUser actor,
                                     Long courseId,
                                     HttpRequestMeta meta,
                                     String requestPath);

    CourseInvitationIssuedVO openInvitation(LoginUser actor,
                                            Long courseId,
                                            OpenCourseInvitationBO bo,
                                            HttpRequestMeta meta,
                                            String requestPath);

    CourseInvitationIssuedVO resetInvitation(LoginUser actor,
                                             Long courseId,
                                             ResetCourseInvitationBO bo,
                                             HttpRequestMeta meta,
                                             String requestPath);

    CourseInvitationVO closeInvitation(LoginUser actor,
                                       Long courseId,
                                       Integer version,
                                       HttpRequestMeta meta,
                                       String requestPath);

    MobileCourseInvitationPreviewVO previewInvitation(LoginUser actor,
                                                      MobileInvitationCodeBO bo,
                                                      HttpRequestMeta meta,
                                                      String requestPath);

    MobileCourseInvitationJoinVO joinByInvitation(LoginUser actor,
                                                  MobileInvitationCodeBO bo,
                                                  HttpRequestMeta meta,
                                                  String requestPath);
}
