package cn.learnloop.system.course.service.mobile;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.mobile.MobileCourseCardVO;
import cn.learnloop.system.course.domain.mobile.MobileCourseDetailVO;
import cn.learnloop.system.course.domain.mobile.MobileCoursePageQueryBO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * Mobile 学生端课程列表、详情与主动退课服务接口（Issue #73）。
 */
public interface IMobileCourseService {

    PageResult<MobileCourseCardVO> pageMyCourses(LoginUser actor,
                                                 MobileCoursePageQueryBO query,
                                                 HttpRequestMeta meta,
                                                 String requestPath);

    MobileCourseDetailVO getMyCourseDetail(LoginUser actor,
                                           Long courseId,
                                           HttpRequestMeta meta,
                                           String requestPath);

    void leaveCourse(LoginUser actor,
                     Long courseId,
                     HttpRequestMeta meta,
                     String requestPath);
}
