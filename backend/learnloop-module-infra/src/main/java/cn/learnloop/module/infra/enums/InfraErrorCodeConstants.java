package cn.learnloop.module.infra.enums;

import cn.learnloop.framework.common.exception.ErrorCode;

/**
 * infra 模块错误码（分段：1_002_000_000 – 1_002_999_999）。
 */
public interface InfraErrorCodeConstants {

    // ========== 文件存储 1_002_001_xxx ==========
    ErrorCode FILE_NOT_EXISTS = new ErrorCode(1_002_001_000, "文件不存在");
    ErrorCode FILE_EMPTY = new ErrorCode(1_002_001_001, "上传文件不能为空");
    ErrorCode FILE_TYPE_NOT_ALLOWED = new ErrorCode(1_002_001_002, "不支持的文件类型");
    ErrorCode FILE_SIZE_EXCEEDED = new ErrorCode(1_002_001_003, "文件大小超过限制");
    ErrorCode FILE_STORAGE_ERROR = new ErrorCode(1_002_001_004, "文件存储异常");

    // ========== AI 模型配置 1_002_002_xxx ==========
    ErrorCode AI_MODEL_NOT_EXISTS = new ErrorCode(1_002_002_000, "AI 模型配置不存在");
    ErrorCode AI_MODEL_TYPE_INVALID = new ErrorCode(1_002_002_001, "不支持的模型类型");
    ErrorCode AI_MODEL_CRYPTO_KEY_MISSING = new ErrorCode(1_002_002_002, "未配置加密密钥 LEARNLOOP_CRYPTO_KEY，请改用环境变量引用 apiKeyEnvVar");
}
