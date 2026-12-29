package cn.learnloop.system.ai.monitoring.service;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.monitoring.domain.vo.AiAdminRebuildResultVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiRuntimeOverviewVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

public interface IAiMonitoringService {

    AiRuntimeOverviewVO getRuntimeOverview(LoginUser actor,
                                           HttpRequestMeta meta,
                                           String requestPath);

    AiAdminRebuildResultVO triggerCourseRebuild(LoginUser actor,
                                                Long courseId,
                                                String idempotencyKey,
                                                HttpRequestMeta meta,
                                                String requestPath);
}
