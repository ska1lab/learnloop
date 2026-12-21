package cn.learnloop.module.course.enums;

import cn.learnloop.framework.common.exception.ErrorCode;

/**
 * course 模块错误码（分段：1_003_000_000 – 1_003_999_999）。
 */
public interface CourseErrorCodeConstants {

    ErrorCode COURSE_NOT_EXISTS = new ErrorCode(1_003_001_000, "课程不存在");
    ErrorCode COURSE_CODE_EXISTS = new ErrorCode(1_003_001_001, "课程编码已存在");
    ErrorCode COURSE_ACCESS_DENIED = new ErrorCode(1_003_001_002, "无权访问该课程资源");

    ErrorCode TASK_NOT_EXISTS = new ErrorCode(1_003_002_000, "任务不存在");
    ErrorCode TASK_NOT_PUBLISHED = new ErrorCode(1_003_002_001, "任务尚未发布");
    ErrorCode SUBMISSION_NOT_EXISTS = new ErrorCode(1_003_002_002, "作业提交不存在");
    ErrorCode EVALUATION_NOT_EXISTS = new ErrorCode(1_003_002_003, "评价记录不存在");

    ErrorCode PLAN_NOT_EXISTS = new ErrorCode(1_003_003_000, "学习计划不存在");
    ErrorCode PLAN_ADJUSTMENT_NOT_EXISTS = new ErrorCode(1_003_003_001, "计划调整建议不存在");
    ErrorCode MATERIAL_NOT_EXISTS = new ErrorCode(1_003_004_000, "课程资料不存在");
}
