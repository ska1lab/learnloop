package cn.learnloop.system.course.service.team;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.team.bo.AddCollaboratorBO;
import cn.learnloop.system.course.domain.team.bo.TeacherLookupBO;
import cn.learnloop.system.course.domain.team.bo.TeacherMemberEventPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.TeacherMemberPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.TransferOwnerBO;
import cn.learnloop.system.course.domain.team.vo.CourseTransferResultVO;
import cn.learnloop.system.course.domain.team.vo.TeacherLookupVO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberEventItemVO;
import cn.learnloop.system.course.domain.team.vo.TeacherMemberItemVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 课程教师团队管理与正常转让服务（#72）。
 */
public interface ICourseTeacherTeamService {

    PageResult<TeacherMemberItemVO> pageTeacherMembers(LoginUser actor,
                                                       Long courseId,
                                                       TeacherMemberPageQueryBO query,
                                                       HttpRequestMeta meta,
                                                       String requestPath);

    PageResult<TeacherMemberEventItemVO> pageMemberEvents(LoginUser actor,
                                                          Long courseId,
                                                          TeacherMemberEventPageQueryBO query,
                                                          HttpRequestMeta meta,
                                                          String requestPath);

    TeacherLookupVO lookupTeacher(LoginUser actor,
                                  Long courseId,
                                  TeacherLookupBO bo,
                                  HttpRequestMeta meta,
                                  String requestPath);

    TeacherMemberItemVO addCollaborator(LoginUser actor,
                                        Long courseId,
                                        AddCollaboratorBO bo,
                                        HttpRequestMeta meta,
                                        String requestPath);

    void removeCollaborator(LoginUser actor,
                            Long courseId,
                            Long targetUserId,
                            HttpRequestMeta meta,
                            String requestPath);

    void leaveCourse(LoginUser actor,
                     Long courseId,
                     HttpRequestMeta meta,
                     String requestPath);

    CourseTransferResultVO transferOwner(LoginUser actor,
                                         Long courseId,
                                         TransferOwnerBO bo,
                                         HttpRequestMeta meta,
                                         String requestPath);
}
