package cn.learnloop.framework.mybatis.core.handler;

import java.util.Optional;

/**
 * 当前操作者用户 ID 提供者（由安全模块实现注入，避免 mybatis starter 反向依赖 security）。
 */
@FunctionalInterface
public interface CurrentUserIdSupplier {

    Optional<String> getCurrentUserId();
}
