package cn.learnloop.system.agent.summary;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

public record SummaryRequest(LoginUser actor, Long courseId, HttpRequestMeta meta, String path) {
    public Long userId() {
        return actor == null ? null : actor.getUserId();
    }
}
