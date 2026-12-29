package cn.learnloop.system.agent.record;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;

public record RecordRequest(LoginUser actor, Long courseId, HttpRequestMeta meta, String path) {
    public Long userId() { return actor.getUserId(); }
}
