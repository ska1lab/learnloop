package cn.learnloop.system.course.service.lifecycle;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.bo.CoursePageQueryBO;
import cn.learnloop.system.course.domain.bo.CourseVersionBO;
import cn.learnloop.system.course.domain.bo.CreateCourseBO;
import cn.learnloop.system.course.domain.bo.UpdateCourseBO;
import cn.learnloop.system.course.domain.vo.CourseCardVO;
import cn.learnloop.system.course.domain.vo.CourseDetailVO;
import cn.learnloop.system.course.domain.vo.TeachingOverviewVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 课程生命周期与教师工作台服务接口（M2.1）。
 */
public interface ICourseService {

    TeachingOverviewVO getTeachingOverview(LoginUser actor, HttpRequestMeta meta, String requestPath);

    PageResult<CourseCardVO> pageTeacherCourses(LoginUser actor,
                                                CoursePageQueryBO query,
                                                HttpRequestMeta meta,
                                                String requestPath);

    CourseDetailVO createCourse(LoginUser actor,
                                CreateCourseBO bo,
                                String idempotencyKey,
                                HttpRequestMeta meta,
                                String requestPath);

    CourseDetailVO getCourseDetail(LoginUser actor,
                                   Long courseId,
                                   HttpRequestMeta meta,
                                   String requestPath);

    CourseDetailVO updateCourse(LoginUser actor,
                                Long courseId,
                                UpdateCourseBO bo,
                                HttpRequestMeta meta,
                                String requestPath);

    CourseDetailVO openCourse(LoginUser actor,
                              Long courseId,
                              CourseVersionBO bo,
                              HttpRequestMeta meta,
                              String requestPath);

    CourseDetailVO archiveCourse(LoginUser actor,
                                 Long courseId,
                                 CourseVersionBO bo,
                                 HttpRequestMeta meta,
                                 String requestPath);

    CourseDetailVO restoreCourse(LoginUser actor,
                                 Long courseId,
                                 CourseVersionBO bo,
                                 HttpRequestMeta meta,
                                 String requestPath);

    void deleteCourse(LoginUser actor,
                      Long courseId,
                      Integer version,
                      HttpRequestMeta meta,
                      String requestPath);
}
