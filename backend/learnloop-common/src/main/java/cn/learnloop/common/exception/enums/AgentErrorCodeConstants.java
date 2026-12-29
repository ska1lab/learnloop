package cn.learnloop.common.exception.enums;

import cn.learnloop.common.exception.ErrorCode;

/**
 * M4 师生智能体业务错误码（400xxx，对应 docs/subsystems/agent-engineering.md）。
 */
public interface AgentErrorCodeConstants {

    ErrorCode AGENT_DRAFT_NOT_FOUND = new ErrorCode(400401, "助手草案不存在或不可访问");
    ErrorCode AGENT_DRAFT_INVALIDATED = new ErrorCode(400402, "草案已失效，请重新生成");
    ErrorCode AGENT_DRAFT_STATE_CONFLICT = new ErrorCode(400403, "当前草案状态不允许该操作");
    ErrorCode AGENT_DRAFT_EXPIRED = new ErrorCode(400404, "草案已过期，请重新生成");
    ErrorCode AGENT_DRAFT_ALREADY_DECIDED = new ErrorCode(400405, "草案已作出不同决定，不能覆盖");
    ErrorCode AGENT_INPUT_INVALID = new ErrorCode(400406, "助手输入不合法");
    ErrorCode AGENT_DISABLED = new ErrorCode(400407, "课程智能助手功能当前已停用");
    ErrorCode AGENT_MODEL_UNAVAILABLE = new ErrorCode(400408, "对话模型暂不可用，请稍后重试或使用手动任务编辑");
    ErrorCode AGENT_INSUFFICIENT_EVIDENCE = new ErrorCode(400409, "当前学生可见资料依据不足，无法生成任务草案");
    ErrorCode AGENT_OUTPUT_INVALID = new ErrorCode(400410, "模型输出无效，未生成草案");
    ErrorCode AGENT_TOOL_REJECTED = new ErrorCode(400411, "模型请求了未授权工具或越权参数");
    ErrorCode AGENT_TOOL_LIMIT = new ErrorCode(400412, "工具调用已达上限，未生成草案");
    ErrorCode AGENT_TIMEOUT = new ErrorCode(400413, "助手运行超时，请稍后重新生成");
    ErrorCode AGENT_CONCURRENT = new ErrorCode(400414, "当前已有助手请求处理中，请稍后重试");
    ErrorCode AGENT_RATE_LIMITED = new ErrorCode(400415, "助手请求过于频繁，请稍后重试");
    ErrorCode AGENT_RUN_FAILED = new ErrorCode(400416, "助手运行失败，请稍后重新生成或使用手动任务编辑");
}
