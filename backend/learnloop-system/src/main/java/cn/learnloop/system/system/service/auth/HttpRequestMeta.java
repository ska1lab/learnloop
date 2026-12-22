package cn.learnloop.system.system.service.auth;

/**
 * 请求上下文元数据（仅用于审计与会话设备记录，绝不包含敏感凭据）。
 */
public record HttpRequestMeta(String clientIp, String userAgent, String deviceInfo) {
}
