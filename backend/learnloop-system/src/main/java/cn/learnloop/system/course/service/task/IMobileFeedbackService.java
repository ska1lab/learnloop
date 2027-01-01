package cn.learnloop.system.course.service.task;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.course.domain.task.MobileRecentFeedbackListVO;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

/**
 * Mobile H5 学生首页近期反馈服务（M5.5 5C）。
 */
public interface IMobileFeedbackService {

    MobileRecentFeedbackListVO getRecentFeedback(LoginUser actor, HttpRequestMeta meta, String requestPath);
}
