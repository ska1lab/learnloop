package cn.learnloop.common.exception.enums;

import cn.learnloop.common.exception.ErrorCode;

/**
 * M3-E09 问答反馈、课程质量汇总与平台运行治理业务错误码（3005xx）。
 */
public interface AiGovernanceErrorCodeConstants {

    // ========== 3005xx 反馈与运行统计 ==========
    ErrorCode QA_FEEDBACK_NOT_ELIGIBLE = new ErrorCode(300501, "当前轮次不支持提交或修改反馈");
    ErrorCode QA_FEEDBACK_INVALID = new ErrorCode(300502, "反馈评价、原因或说明不合法");
    ErrorCode QA_FEEDBACK_NOT_FOUND = new ErrorCode(300503, "当前轮次没有可撤回的有效反馈");
    ErrorCode QA_QUALITY_RANGE_INVALID = new ErrorCode(300504, "统计日期范围无效");
    ErrorCode AI_MONITORING_COURSE_NOT_FOUND = new ErrorCode(300505, "目标课程不存在或不可执行维护性重建");
}
