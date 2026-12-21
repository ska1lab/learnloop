package cn.learnloop.module.ai.enums;

import cn.learnloop.framework.common.exception.ErrorCode;

/**
 * ai 模块错误码（分段：1_004_000_000 – 1_004_999_999）。
 */
public interface AiErrorCodeConstants {

    ErrorCode RAG_INDEX_FAILED = new ErrorCode(1_004_001_000, "资料向量索引构建失败");
    ErrorCode RAG_MATERIAL_EMPTY = new ErrorCode(1_004_001_001, "资料正文为空，无法建立索引");

    ErrorCode AGENT_DRAFT_NOT_EXISTS = new ErrorCode(1_004_002_000, "智能体草案不存在");
    ErrorCode AGENT_DRAFT_TYPE_INVALID = new ErrorCode(1_004_002_001, "不支持的草案类型");
    ErrorCode AGENT_DRAFT_ALREADY_DECIDED = new ErrorCode(1_004_002_002, "该草案已完成人工确认，不可重复操作");
}
