package cn.learnloop.system.infra.service;

import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.system.system.service.auth.HttpRequestMeta;
import org.springframework.web.multipart.MultipartFile;

public interface IAvatarService {
    /** managedId 仅来自管理端路径，本人入口固定为空。 */
    record Target(LoginUser actor, Long managedId, HttpRequestMeta meta, String path) {
        public Long id() {
            return managedId == null ? actor.getUserId() : managedId;
        }
    }

    String upload(Target target, MultipartFile file);

    byte[] read(Target target, String version);
}
