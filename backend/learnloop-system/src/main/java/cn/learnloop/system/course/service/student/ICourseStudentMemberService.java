package cn.learnloop.system.course.service.student;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.student.CourseMemberAddBO;
import cn.learnloop.system.course.domain.student.CourseMemberEventItemVO;
import cn.learnloop.system.course.domain.student.CourseMemberEventPageQueryBO;
import cn.learnloop.system.course.domain.student.CourseMemberItemVO;
import cn.learnloop.system.course.domain.student.CourseMemberLookupBO;
import cn.learnloop.system.course.domain.student.CourseMemberLookupVO;
import cn.learnloop.system.course.domain.student.CourseMemberPageQueryBO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 课程学生成员管理与成员变更记录服务接口（Issue #73）。
 */
public interface ICourseStudentMemberService {

    PageResult<CourseMemberItemVO> pageStudentMembers(LoginUser actor,
                                                      Long courseId,
                                                      CourseMemberPageQueryBO query,
                                                      HttpRequestMeta meta,
                                                      String requestPath);

    PageResult<CourseMemberEventItemVO> pageCourseMemberEvents(LoginUser actor,
                                                               Long courseId,
                                                               CourseMemberEventPageQueryBO query,
                                                               HttpRequestMeta meta,
                                                               String requestPath);

    CourseMemberLookupVO lookupStudent(LoginUser actor,
                                       Long courseId,
                                       CourseMemberLookupBO bo,
                                       HttpRequestMeta meta,
                                       String requestPath);

    CourseMemberItemVO addOrRestoreStudent(LoginUser actor,
                                           Long courseId,
                                           CourseMemberAddBO bo,
                                           HttpRequestMeta meta,
                                           String requestPath);

    void removeStudent(LoginUser actor,
                       Long courseId,
                       Long studentUserId,
                       HttpRequestMeta meta,
                       String requestPath);
}
