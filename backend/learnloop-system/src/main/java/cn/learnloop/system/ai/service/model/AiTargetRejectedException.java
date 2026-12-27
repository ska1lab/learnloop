package cn.learnloop.system.ai.service.model;

/**
 * 保存模型地址/凭据时的稳定拒绝原因（由服务层映射为业务错误码）。
 */
public class AiTargetRejectedException extends RuntimeException {

    public enum Reason {
        INVALID_URL,
        NOT_APPROVED,
        FORBIDDEN_ADDRESS,
        KEYLESS_NOT_ALLOWED
    }

    private final Reason reason;

    public AiTargetRejectedException(Reason reason) {
        super(reason.name());
        this.reason = reason;
    }

    public Reason getReason() {
        return reason;
    }
}
