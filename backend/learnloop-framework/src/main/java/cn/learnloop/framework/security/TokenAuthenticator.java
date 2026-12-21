package cn.learnloop.framework.security;

import java.util.Optional;

/**
 * Token 认证扩展点（后续由业务层实现 Redis/PG 双 Token 校验）。
 * 默认实现遵循 fail-closed 原则，返回 {@link Optional#empty()}。
 */
@FunctionalInterface
public interface TokenAuthenticator {

    Optional<LoginUser> authenticate(String accessToken);
}
