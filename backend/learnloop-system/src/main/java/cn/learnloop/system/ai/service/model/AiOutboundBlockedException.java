package cn.learnloop.system.ai.service.model;

/**
 * 运行时出站目标被策略拒绝（未批准、非 HTTPS、回环/私网/元数据地址等）。不可重试。
 */
public class AiOutboundBlockedException extends RuntimeException {

    public AiOutboundBlockedException() {
        super("AI outbound target blocked");
    }
}
