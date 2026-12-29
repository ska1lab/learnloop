package cn.learnloop.common.exception.enums;

import cn.learnloop.common.exception.ErrorCode;

/**
 * M2 课程模块六位业务错误码（200xxx，对齐 docs/subsystems/course-api.md）。
 * <p>普通业务冲突返回 HTTP 200 且 code 非 0；权限不足/跨课访问返回 HTTP 403；依赖不可用返回 HTTP 503。</p>
 */
public interface CourseErrorCodeConstants {

    // ========== 2000xx 课程生命周期 ==========
    ErrorCode COURSE_DUPLICATE_OFFERING = new ErrorCode(200001, "同一学期已存在同名同班课程");
    ErrorCode COURSE_STATUS_NOT_ALLOWED = new ErrorCode(200002, "当前课程状态不允许执行该操作");
    ErrorCode COURSE_NOT_EMPTY = new ErrorCode(200003, "课程已包含其他成员或教学数据，不能删除");
    ErrorCode COURSE_DUPLICATE_ARCHIVED_OFFERING = new ErrorCode(200004, "同一学期已存在同名同班已归档课程，可恢复原课程");

    // ========== 2001xx 成员（供 #72/#73 复用） ==========
    ErrorCode COURSE_MEMBER_ALREADY_JOINED = new ErrorCode(200101, "该用户已是本课程成员");
    ErrorCode COURSE_MEMBER_CONDITION_NOT_MET = new ErrorCode(200102, "目标账号不满足添加条件");
    ErrorCode COURSE_TRANSFER_CONFLICT = new ErrorCode(200103, "课程负责人转让发生冲突");

    // ========== 2002xx 邀请码（供 #74 复用） ==========
    ErrorCode COURSE_INVITATION_UNAVAILABLE = new ErrorCode(200201, "邀请码不可用");

    // ========== 2003xx 知识点体系（#75） ==========
    ErrorCode KNOWLEDGE_POINT_DUPLICATE_NAME = new ErrorCode(200301, "同一层级下已存在同名节点");
    ErrorCode KNOWLEDGE_POINT_STRUCTURE_CONFLICT = new ErrorCode(200302, "知识点目录结构或前置关系冲突");
    ErrorCode KNOWLEDGE_POINT_REFERENCED = new ErrorCode(200303, "节点存在子节点或关联引用，不能删除");

    // ========== 2004xx 教学任务（#77） ==========
    ErrorCode COURSE_TASK_PUBLISH_NOT_READY = new ErrorCode(200401, "任务不满足发布条件，请完善内容并移除已停用知识点");
    ErrorCode COURSE_TASK_WITHDRAWN = new ErrorCode(200402, "任务已撤回，不允许执行该操作");
    ErrorCode COURSE_TASK_UPDATE_NOT_ALLOWED = new ErrorCode(200403, "当前任务状态不允许执行该修改");

    // ========== 2005xx 学生任务执行与个人进度（#78） ==========
    ErrorCode COURSE_TASK_PROGRESS_NOT_CHANGEABLE = new ErrorCode(200501, "当前学习进度不可更改，请刷新后重试");

    // ========== 2006xx 学情统计（#80） ==========
    ErrorCode COURSE_ANALYTICS_BATCH_UNAVAILABLE = new ErrorCode(200601, "该课程统计批次暂不可用");

    // ========== 2007xx 异常交接（供 #72 复用） ==========
    ErrorCode COURSE_HANDOVER_CONDITION_CHANGED = new ErrorCode(200701, "课程交接条件已变化，请刷新后重试");
    ErrorCode COURSE_HANDOVER_DUPLICATE_OFFERING = new ErrorCode(200702, "交接会导致目标教师重复开课冲突");

    // ========== 2008xx 导入（供 #73/#76 复用） ==========
    ErrorCode COURSE_IMPORT_LIMIT_EXCEEDED = new ErrorCode(200801, "导入文件大小或行数超出限制");
    ErrorCode COURSE_IMPORT_TEMPLATE_INVALID = new ErrorCode(200802, "导入模板无效");
    ErrorCode COURSE_IMPORT_PREVIEW_CHANGED = new ErrorCode(200803, "导入预览已变化，请重新预览");

    // ========== 2009xx 通用并发与幂等 ==========
    ErrorCode COURSE_VERSION_CONFLICT = new ErrorCode(200901, "数据已被其他操作修改，请刷新后核对");
    ErrorCode COURSE_IDEMPOTENCY_CONFLICT = new ErrorCode(200902, "同一请求标识提交了不同参数");

    // ========== 2010xx 作业提交与人工评价（M4 MVP-02 #115） ==========
    ErrorCode COURSE_TASK_SUBMISSION_ALREADY_EXISTS = new ErrorCode(201001, "该作业已提交，不能重复提交");
    ErrorCode COURSE_TASK_COMPLETION_MODE_NOT_ALLOWED = new ErrorCode(201002, "当前任务完成方式不支持该操作");
    ErrorCode COURSE_TASK_SUBMISSION_PAST_DUE = new ErrorCode(201003, "已超过截止时间，不能提交作业");
    ErrorCode COURSE_TASK_EVALUATION_ALREADY_EXISTS = new ErrorCode(201004, "该作答已发布评价，请使用修正操作");

    // ========== 2011xx 七天学习计划（M4 MVP-04 #124） ==========
    ErrorCode STUDY_PLAN_NOT_FOUND = new ErrorCode(201101, "当前课程尚无生效学习计划");
    ErrorCode STUDY_PLAN_ITEM_COMPLETED = new ErrorCode(201102, "已完成计划项不可修改或删除");
    ErrorCode STUDY_PLAN_ITEM_NOT_FOUND = new ErrorCode(201103, "计划项不存在或不属于当前计划");
}
