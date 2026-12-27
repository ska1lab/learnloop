package cn.learnloop.system.course.service.analytics;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.analytics.AnalyticsTrendVO;
import cn.learnloop.system.course.domain.analytics.MobileCourseAnalyticsVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * Mobile H5 学生本人学习概览服务（M2.4 T10 / Issue #80）。
 */
public interface IMobileCourseAnalyticsService {

    MobileCourseAnalyticsVO getMyAnalytics(LoginUser actor,
                                           Long courseId,
                                           HttpRequestMeta meta,
                                           String requestPath);

    AnalyticsTrendVO getMyTrend(LoginUser actor,
                                Long courseId,
                                String range,
                                String from,
                                String to,
                                HttpRequestMeta meta,
                                String requestPath);
}
