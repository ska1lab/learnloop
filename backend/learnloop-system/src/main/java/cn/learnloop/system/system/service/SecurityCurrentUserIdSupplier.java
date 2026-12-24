package cn.learnloop.system.system.service;

import cn.learnloop.framework.handler.CurrentUserIdSupplier;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * 基于当前安全上下文提供操作者用户 ID，供 MyBatis-Plus {@code DefaultDBFieldHandler} 自动填充。
 */
@Component
public class SecurityCurrentUserIdSupplier implements CurrentUserIdSupplier {

    @Override
    public Optional<String> getCurrentUserId() {
        return SecurityFrameworkUtils.getLoginUser()
                .map(LoginUser::getUserId)
                .map(String::valueOf);
    }
}
