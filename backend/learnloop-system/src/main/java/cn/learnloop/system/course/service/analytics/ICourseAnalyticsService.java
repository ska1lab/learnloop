package cn.learnloop.system.course.service.analytics;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTrendVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsAttentionVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsOverviewVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshotListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentDetailVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentPageVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsTaskPageVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * 教师端课程学情统计服务（M2.4 T10/T11）：LIVE 与归档/基线快照共用统一数据集。
 */
public interface ICourseAnalyticsService {

    default CourseAnalyticsOverviewVO getOverview(LoginUser actor,
                                                  Long courseId,
                                                  HttpRequestMeta meta,
                                                  String requestPath) {
        return getOverview(actor, courseId, null, meta, requestPath);
    }

    CourseAnalyticsOverviewVO getOverview(LoginUser actor,
                                          Long courseId,
                                          Long snapshotId,
                                          HttpRequestMeta meta,
                                          String requestPath);

    default CourseAnalyticsTaskPageVO pageTasks(LoginUser actor,
                                                Long courseId,
                                                AnalyticsTaskPageQueryBO query,
                                                HttpRequestMeta meta,
                                                String requestPath) {
        return pageTasks(actor, courseId, null, query, meta, requestPath);
    }

    CourseAnalyticsTaskPageVO pageTasks(LoginUser actor,
                                        Long courseId,
                                        Long snapshotId,
                                        AnalyticsTaskPageQueryBO query,
                                        HttpRequestMeta meta,
                                        String requestPath);

    default CourseAnalyticsStudentPageVO pageStudents(LoginUser actor,
                                                      Long courseId,
                                                      AnalyticsStudentPageQueryBO query,
                                                      HttpRequestMeta meta,
                                                      String requestPath) {
        return pageStudents(actor, courseId, null, query, meta, requestPath);
    }

    CourseAnalyticsStudentPageVO pageStudents(LoginUser actor,
                                              Long courseId,
                                              Long snapshotId,
                                              AnalyticsStudentPageQueryBO query,
                                              HttpRequestMeta meta,
                                              String requestPath);

    default CourseAnalyticsStudentDetailVO getStudentDetail(LoginUser actor,
                                                            Long courseId,
                                                            Long userId,
                                                            HttpRequestMeta meta,
                                                            String requestPath) {
        return getStudentDetail(actor, courseId, userId, null, meta, requestPath);
    }

    CourseAnalyticsStudentDetailVO getStudentDetail(LoginUser actor,
                                                    Long courseId,
                                                    Long userId,
                                                    Long snapshotId,
                                                    HttpRequestMeta meta,
                                                    String requestPath);

    default CourseAnalyticsKnowledgeListVO listKnowledgePoints(LoginUser actor,
                                                               Long courseId,
                                                               HttpRequestMeta meta,
                                                               String requestPath) {
        return listKnowledgePoints(actor, courseId, null, meta, requestPath);
    }

    CourseAnalyticsKnowledgeListVO listKnowledgePoints(LoginUser actor,
                                                       Long courseId,
                                                       Long snapshotId,
                                                       HttpRequestMeta meta,
                                                       String requestPath);

    CourseAnalyticsSnapshotListVO listSnapshots(LoginUser actor,
                                                 Long courseId,
                                                 HttpRequestMeta meta,
                                                 String requestPath);

    AnalyticsTrendVO getTrend(LoginUser actor,
                              Long courseId,
                              Long snapshotId,
                              String range,
                              String from,
                              String to,
                              HttpRequestMeta meta,
                              String requestPath);

    CourseAnalyticsAttentionVO getAttention(LoginUser actor,
                                            Long courseId,
                                            Long snapshotId,
                                            HttpRequestMeta meta,
                                            String requestPath);
}
