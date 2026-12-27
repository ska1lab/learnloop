package cn.learnloop.common.exception.enums;

import cn.learnloop.common.exception.ErrorCode;

/**
 * M3 课程资料模块六位业务错误码（3000xx 文件校验与隐藏内容、3001xx 版本/配额/回收站、3009xx 并发与幂等）。
 * <p>对齐 docs/subsystems/rag-engineering.md。普通业务冲突返回 HTTP 200 且 code 非 0；
 * 权限不足/跨课访问返回 HTTP 403；依赖不可用返回 HTTP 503。</p>
 */
public interface MaterialErrorCodeConstants {

    // ========== 3000xx 文件与内容校验 ==========
    ErrorCode MATERIAL_FILE_REQUIRED = new ErrorCode(300001, "请提交单个资料文件");
    ErrorCode MATERIAL_FILE_EMPTY = new ErrorCode(300002, "文件内容为空");
    ErrorCode MATERIAL_FILE_INVALID = new ErrorCode(300003, "文件格式无效或内容损坏");
    ErrorCode MATERIAL_FILE_TOO_LARGE = new ErrorCode(300004, "文件大小超出该格式上限");
    ErrorCode MATERIAL_FORMAT_UNSUPPORTED = new ErrorCode(300005, "仅支持 PDF、PPTX、DOCX、TXT 或 Markdown 文件");
    ErrorCode MATERIAL_MACRO_NOT_ALLOWED = new ErrorCode(300006, "不支持包含宏的文档");
    ErrorCode MATERIAL_FILENAME_INVALID = new ErrorCode(300007, "文件名无效或过长");
    ErrorCode MATERIAL_HIDDEN_CONTENT_UNCONFIRMED = new ErrorCode(300008, "当前版本含隐藏页或演讲者备注，需教师确认后才能对全课开放");
    ErrorCode MATERIAL_HIDDEN_CONTENT_INDETERMINATE = new ErrorCode(300009, "当前版本隐藏内容检测不可靠，不能对学生开放");
    ErrorCode MATERIAL_HIDDEN_CONFIRM_NOT_ALLOWED = new ErrorCode(300010, "仅检测到隐藏内容的版本可执行确认");

    // ========== 3001xx 版本、配额与回收站 ==========
    ErrorCode MATERIAL_NOT_FOUND = new ErrorCode(300101, "资料不存在或不可用");
    ErrorCode MATERIAL_QUOTA_EXCEEDED = new ErrorCode(300102, "课程资料配额不足，无法上传该文件");
    ErrorCode MATERIAL_DUPLICATE_FILE = new ErrorCode(300103, "本课程已存在相同内容的资料");
    ErrorCode MATERIAL_CANDIDATE_EXISTS = new ErrorCode(300104, "当前资料已有待处理的替换版本");
    ErrorCode MATERIAL_NOT_AVAILABLE = new ErrorCode(300105, "资料当前不可访问或已清理");
    ErrorCode MATERIAL_NOT_DELETED = new ErrorCode(300106, "资料不在回收站中");
    ErrorCode MATERIAL_RESTORE_EXPIRED = new ErrorCode(300107, "资料已超过可恢复期限");
    ErrorCode MATERIAL_PURGED = new ErrorCode(300108, "资料内容已永久清理");
    ErrorCode MATERIAL_ORIGINAL_MISSING = new ErrorCode(300109, "资料原件缺失，无法读取");
    ErrorCode MATERIAL_RANGE_NOT_SATISFIABLE = new ErrorCode(300110, "请求的字节范围无效");
    ErrorCode MATERIAL_VERSION_NOT_FOUND = new ErrorCode(300111, "资料版本不存在");
    ErrorCode MATERIAL_VERSION_NOT_PUBLISHABLE = new ErrorCode(300112, "版本当前状态不允许发布或切换");

    // ========== 3009xx 并发、幂等与状态冲突 ==========
    ErrorCode MATERIAL_VERSION_CONFLICT = new ErrorCode(300901, "数据已被其他操作修改，请刷新后核对");
    ErrorCode MATERIAL_IDEMPOTENCY_CONFLICT = new ErrorCode(300902, "同一请求标识提交了不同参数");
    ErrorCode MATERIAL_IDEMPOTENCY_KEY_REQUIRED = new ErrorCode(300903, "缺少或无效的 Idempotency-Key");
}
