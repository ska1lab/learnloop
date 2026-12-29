package cn.learnloop.system.ai.qa.service;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.ai.qa.domain.bo.CourseQaQualityQueryBO;
import cn.learnloop.system.ai.qa.domain.vo.CourseQaQualityVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

public interface ICourseQaQualityService {

    CourseQaQualityVO getCourseQuality(LoginUser actor,
                                       Long courseId,
                                       CourseQaQualityQueryBO query,
                                       HttpRequestMeta meta,
                                       String requestPath);
}
