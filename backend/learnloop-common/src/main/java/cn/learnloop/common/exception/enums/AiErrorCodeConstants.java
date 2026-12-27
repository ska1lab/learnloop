package cn.learnloop.common.exception.enums;

import cn.learnloop.common.exception.ErrorCode;

/**
 * M3 AI 模型配置与服务调用错误码。
 * <p>3002xx 向量空间与重建门禁；3003xx 模型配置、凭据、出口与可用性；3009xx 并发、幂等与状态冲突。
 * 普通业务错误沿用 HTTP 200 + 业务码；权限不足仍为 HTTP 403，依赖不可用返回 HTTP 503。</p>
 */
public interface AiErrorCodeConstants {

    // ========== 3002xx 向量空间与切换门禁 ==========
    ErrorCode AI_EMBEDDING_SPACE_SWITCH_UNSUPPORTED = new ErrorCode(300201, "当前尚未具备向量空间重建能力，不能切换向量语义空间");
    ErrorCode AI_EMBEDDING_SPACE_SWITCH_CONFIRM_REQUIRED = new ErrorCode(300202, "切换向量空间需要明确确认重建影响");
    ErrorCode AI_EMBEDDING_SPACE_UNAVAILABLE = new ErrorCode(300203, "向量空间信息不可用");

    // ========== 3003xx 模型配置、凭据、出口与可用性 ==========
    ErrorCode AI_MODEL_CONFIG_NOT_FOUND = new ErrorCode(300301, "模型配置不存在或已删除");
    ErrorCode AI_MODEL_VERSION_NOT_FOUND = new ErrorCode(300302, "模型配置版本不存在");
    ErrorCode AI_MODEL_TARGET_NOT_APPROVED = new ErrorCode(300303, "模型服务地址不在部署方批准的目标范围内");
    ErrorCode AI_MODEL_CREDENTIAL_REAUTHORIZATION_REQUIRED = new ErrorCode(300304, "变更模型服务地址必须重新提供或清除凭据");
    ErrorCode AI_MODEL_KEYLESS_TARGET_NOT_ALLOWED = new ErrorCode(300305, "仅获准的本地模型服务允许无凭据访问");
    ErrorCode AI_MODEL_CREDENTIAL_UNAVAILABLE = new ErrorCode(300306, "模型凭据保护或解密不可用");
    ErrorCode AI_MODEL_UNAVAILABLE = new ErrorCode(300307, "模型当前不可用或已停用");
    ErrorCode AI_MODEL_TEST_NOT_PASSED = new ErrorCode(300308, "该模型版本尚未通过当前版本的连通性测试");

    // ========== 3009xx 并发、幂等与状态冲突 ==========
    ErrorCode AI_MODEL_VERSION_CONFLICT = new ErrorCode(300901, "模型配置或运行状态已变更，请刷新后核对");
    ErrorCode AI_MODEL_IDEMPOTENCY_CONFLICT = new ErrorCode(300902, "同一请求标识提交了不同参数");
    ErrorCode AI_MODEL_IDEMPOTENCY_IN_PROGRESS = new ErrorCode(300903, "相同请求正在处理中，请稍后重试");
    ErrorCode AI_MODEL_STATE_CONFLICT = new ErrorCode(300904, "当前模型配置状态不允许执行该操作");
}
