package cn.learnloop.common.exception.enums;

import cn.learnloop.common.exception.ErrorCode;

/**
 * 课程 RAG 索引执行、重建与恢复错误码（M3-E06）。消息为脱敏中文提示，不含供应商细节或内部路径。
 */
public interface IndexErrorCodeConstants {

    // ========== 索引任务 / 重建状态段 300204–300210 ==========
    ErrorCode INDEX_JOB_NOT_FOUND = new ErrorCode(300204, "索引任务不存在");
    ErrorCode INDEX_JOB_STATE_CONFLICT = new ErrorCode(300205, "当前索引任务状态不允许执行该操作");
    ErrorCode INDEX_REBUILD_NOT_AVAILABLE = new ErrorCode(300206, "当前没有需要重建的课程资料");
    ErrorCode INDEX_REBUILD_TARGET_NOT_FOUND = new ErrorCode(300207, "重建目标不存在或资料未处于待重建状态");
    ErrorCode INDEX_REBUILD_TARGET_STATE_CONFLICT = new ErrorCode(300208, "当前重建目标状态不允许执行该操作");
    ErrorCode INDEX_PREVIEW_NOT_AVAILABLE = new ErrorCode(300209, "当前资料版本尚无可用索引预览");
    ErrorCode INDEX_CONFIG_UNSUPPORTED = new ErrorCode(300210, "当前向量模型配置不支持索引");

    // ========== 版本 / 幂等冲突段 300901–300903 ==========
    ErrorCode INDEX_VERSION_CONFLICT = new ErrorCode(300901, "资料或索引数据已被其他操作修改，请刷新后核对");
    ErrorCode INDEX_IDEMPOTENCY_CONFLICT = new ErrorCode(300902, "同一请求标识提交了不同参数");
    ErrorCode INDEX_IDEMPOTENCY_IN_PROGRESS = new ErrorCode(300903, "相同请求正在处理中，请稍后重试");
}
