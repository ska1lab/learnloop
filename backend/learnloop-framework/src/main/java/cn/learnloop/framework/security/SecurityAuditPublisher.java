package cn.learnloop.framework.security;

import jakarta.servlet.http.HttpServletRequest;

/**
 * 安全过滤链与鉴权拒绝事件审计发布器（可选实现，默认空操作）。
 */
@FunctionalInterface
public interface SecurityAuditPublisher {

    /**
     * 记录一次拒绝访问事件，严禁包含令牌、密码或其摘要。
     */
    void publishAccessDenied(HttpServletRequest request, LoginUser loginUser, String reason);
}
