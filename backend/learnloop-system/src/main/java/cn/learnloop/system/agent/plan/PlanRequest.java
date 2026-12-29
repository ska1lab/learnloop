package cn.learnloop.system.agent.plan;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

public record PlanRequest(LoginUser actor, Long courseId, HttpRequestMeta meta, String path) {
    public Long userId() { return actor.getUserId(); }
}
