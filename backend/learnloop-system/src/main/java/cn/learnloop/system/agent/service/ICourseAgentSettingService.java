package cn.learnloop.system.agent.service;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.agent.domain.bo.CourseAgentSettingBO;
import cn.learnloop.system.agent.domain.vo.CourseAgentSettingVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

public interface ICourseAgentSettingService {

    CourseAgentSettingVO get(LoginUser actor, Long courseId, HttpRequestMeta meta, String requestPath);

    CourseAgentSettingVO update(LoginUser actor, Long courseId, CourseAgentSettingBO body,
                                HttpRequestMeta meta, String requestPath);
}
