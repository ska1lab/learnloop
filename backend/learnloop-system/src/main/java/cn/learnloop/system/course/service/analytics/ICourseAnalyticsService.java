package cn.learnloop.system.course.service.analytics;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskPageQueryBO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsOverviewVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentDetailVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentPageVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsTaskPageVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 教师端课程实时学情统计服务（M2.4 T10 / Issue #80）。
 */
public interface ICourseAnalyticsService {

    CourseAnalyticsOverviewVO getOverview(LoginUser actor,
                                          Long courseId,
                                          HttpRequestMeta meta,
                                          String requestPath);

    CourseAnalyticsTaskPageVO pageTasks(LoginUser actor,
                                        Long courseId,
                                        AnalyticsTaskPageQueryBO query,
                                        HttpRequestMeta meta,
                                        String requestPath);

    CourseAnalyticsStudentPageVO pageStudents(LoginUser actor,
                                              Long courseId,
                                              AnalyticsStudentPageQueryBO query,
                                              HttpRequestMeta meta,
                                              String requestPath);

    CourseAnalyticsStudentDetailVO getStudentDetail(LoginUser actor,
                                                    Long courseId,
                                                    Long userId,
                                                    HttpRequestMeta meta,
                                                    String requestPath);

    CourseAnalyticsKnowledgeListVO listKnowledgePoints(LoginUser actor,
                                                       Long courseId,
                                                       HttpRequestMeta meta,
                                                       String requestPath);
}
