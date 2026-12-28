package cn.learnloop.common.exception.enums;

import cn.learnloop.common.exception.ErrorCode;

/**
 * M3-E07 课程问答、会话、轮次与引用业务错误码（3004xx 与幂等 300902）。
 */
public interface QaErrorCodeConstants {

    // ========== 3004xx 会话、问答与引用 ==========
    ErrorCode QA_CONVERSATION_NOT_FOUND = new ErrorCode(300401, "问答会话不存在或不可访问");
    ErrorCode QA_TURN_NOT_FOUND = new ErrorCode(300402, "问答轮次不存在或不可访问");
    ErrorCode QA_TURN_LIMIT_REACHED = new ErrorCode(300403, "当前会话已达到 50 轮上限，请新建会话");
    ErrorCode QA_CONVERSATION_BUSY = new ErrorCode(300404, "当前会话仍有处理中的问答，请稍后重试");
    ErrorCode QA_SCOPE_INVALID = new ErrorCode(300405, "问答范围无效");
    ErrorCode QA_SCOPE_UNAVAILABLE = new ErrorCode(300406, "当前问答范围已失效，请新建会话");
    ErrorCode QA_CITATION_NOT_FOUND = new ErrorCode(300407, "引用不存在或不可访问");
    ErrorCode QA_CITATION_RESTRICTED = new ErrorCode(300408, "当前引用受保护，无法查看原文");
    ErrorCode QA_TURN_STATE_CONFLICT = new ErrorCode(300409, "当前轮次状态不允许该操作");

    // ========== 3009xx 幂等与冲突 ==========
    ErrorCode QA_IDEMPOTENCY_CONFLICT = new ErrorCode(300902, "同一请求标识提交了不同参数");
}
