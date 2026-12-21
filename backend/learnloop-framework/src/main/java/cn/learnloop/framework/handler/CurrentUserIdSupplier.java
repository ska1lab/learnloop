package cn.learnloop.framework.handler;

import java.util.Optional;

/**
 * 当前操作者用户 ID 提供者（由后续认证模块实现注入，解耦持久层与安全实现）。
 */
@FunctionalInterface
public interface CurrentUserIdSupplier {

    Optional<String> getCurrentUserId();
}
