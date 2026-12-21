package cn.learnloop.module.course.controller;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.framework.security.core.SecurityFrameworkUtils;
import cn.learnloop.module.course.dal.dataobject.*;
import cn.learnloop.module.course.service.loop.CourseLoopService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Tag(name = "课程教学闭环")
@RestController
@RequestMapping("/api/course/{courseId}")
public class CourseLoopController {

    private final CourseLoopService loopService;

    public CourseLoopController(CourseLoopService loopService) {
        this.loopService = loopService;
    }

    // ========== 知识点 ==========
    @Operation(summary = "查询课程知识点")
    @GetMapping("/knowledge-points")
    @PreAuthorize("@ss.hasPermission('course:query')")
    public CommonResult<List<KnowledgePointDO>> listKnowledgePoints(@PathVariable("courseId") Long courseId) {
        return CommonResult.success(loopService.listKnowledgePoints(courseId, currentUserId()));
    }

    @Operation(summary = "新增课程知识点（教师）")
    @PostMapping("/knowledge-points")
    @PreAuthorize("@ss.hasPermission('course:manage')")
    public CommonResult<Long> createKnowledgePoint(@PathVariable("courseId") Long courseId,
                                                   @Valid @RequestBody KnowledgePointReqVO req) {
        return CommonResult.success(loopService.createKnowledgePoint(
                courseId, currentUserId(), req.getParentId(), req.getName(), req.getCode(), req.getDescription(), req.getSort()));
    }

    // ========== 课程资料 ==========
    @Operation(summary = "查询课程资料（按可见范围过滤）")
    @GetMapping("/materials")
    @PreAuthorize("@ss.hasPermission('course:query')")
    public CommonResult<List<CourseMaterialDO>> listMaterials(@PathVariable("courseId") Long courseId) {
        return CommonResult.success(loopService.listMaterials(courseId, currentUserId()));
    }

    @Operation(summary = "新增课程资料（教师）")
    @PostMapping("/materials")
    @PreAuthorize("@ss.hasPermission('course:manage')")
    public CommonResult<Long> createMaterial(@PathVariable("courseId") Long courseId,
                                             @Valid @RequestBody MaterialReqVO req) {
        return CommonResult.success(loopService.createMaterial(
                courseId, currentUserId(), req.getKnowledgePointId(), req.getFileId(),
                req.getTitle(), req.getContentText(), req.getVisibility()));
    }

    // ========== 教学任务 ==========
    @Operation(summary = "查询课程任务（学生仅见已发布）")
    @GetMapping("/tasks")
    @PreAuthorize("@ss.hasPermission('course:query')")
    public CommonResult<List<CourseTaskDO>> listTasks(@PathVariable("courseId") Long courseId) {
        return CommonResult.success(loopService.listTasks(courseId, currentUserId()));
    }

    @Operation(summary = "创建任务草稿（教师）")
    @PostMapping("/tasks")
    @PreAuthorize("@ss.hasPermission('course:task:manage')")
    public CommonResult<Long> createTask(@PathVariable("courseId") Long courseId,
                                         @Valid @RequestBody TaskReqVO req) {
        return CommonResult.success(loopService.createDraftTask(
                courseId, currentUserId(), req.getKnowledgePointId(), req.getTitle(), req.getDescription(), req.getDueTime()));
    }

    @Operation(summary = "确认发布任务（教师）")
    @PostMapping("/tasks/{taskId}/publish")
    @PreAuthorize("@ss.hasPermission('course:task:manage')")
    public CommonResult<Void> publishTask(@PathVariable("courseId") Long courseId,
                                          @PathVariable("taskId") Long taskId) {
        loopService.publishTask(courseId, taskId, currentUserId());
        return CommonResult.success();
    }

    // ========== 作业提交 & 评价 ==========
    @Operation(summary = "提交作业（课程成员）")
    @PostMapping("/tasks/{taskId}/submissions")
    @PreAuthorize("@ss.hasPermission('course:task:submit')")
    public CommonResult<Long> submitTask(@PathVariable("courseId") Long courseId,
                                         @PathVariable("taskId") Long taskId,
                                         @RequestBody SubmissionReqVO req) {
        return CommonResult.success(loopService.submitTask(
                courseId, taskId, currentUserId(), req.getContent(), req.getAttachmentFileId()));
    }

    @Operation(summary = "查看作业提交（学生仅本人，教师见本课程全部）")
    @GetMapping("/tasks/{taskId}/submissions")
    @PreAuthorize("@ss.hasPermission('course:query')")
    public CommonResult<List<TaskSubmissionDO>> listSubmissions(@PathVariable("courseId") Long courseId,
                                                                @PathVariable("taskId") Long taskId) {
        return CommonResult.success(loopService.listSubmissions(courseId, taskId, currentUserId()));
    }

    @Operation(summary = "创建评价草稿（教师）")
    @PostMapping("/submissions/{submissionId}/evaluations")
    @PreAuthorize("@ss.hasPermission('course:eval:manage')")
    public CommonResult<Long> createEvaluation(@PathVariable("courseId") Long courseId,
                                               @PathVariable("submissionId") Long submissionId,
                                               @RequestBody EvaluationReqVO req) {
        return CommonResult.success(loopService.createDraftEvaluation(
                courseId, submissionId, currentUserId(), req.getScore(), req.getFeedback()));
    }

    @Operation(summary = "确认评价并更新提交状态（教师）")
    @PostMapping("/evaluations/{evalId}/confirm")
    @PreAuthorize("@ss.hasPermission('course:eval:manage')")
    public CommonResult<Void> confirmEvaluation(@PathVariable("courseId") Long courseId,
                                                @PathVariable("evalId") Long evalId) {
        loopService.confirmEvaluation(courseId, evalId, currentUserId());
        return CommonResult.success();
    }

    // ========== 个人笔记 & 错题 ==========
    @Operation(summary = "查询本人课程笔记")
    @GetMapping("/notes")
    @PreAuthorize("@ss.hasPermission('course:record:manage')")
    public CommonResult<List<NoteDO>> listNotes(@PathVariable("courseId") Long courseId) {
        return CommonResult.success(loopService.listMyNotes(courseId, currentUserId()));
    }

    @Operation(summary = "查询笔记详情（仅本人）")
    @GetMapping("/notes/{noteId}")
    @PreAuthorize("@ss.hasPermission('course:record:manage')")
    public CommonResult<NoteDO> getNote(@PathVariable("courseId") Long courseId,
                                        @PathVariable("noteId") Long noteId) {
        return CommonResult.success(loopService.getNote(courseId, noteId, currentUserId()));
    }

    @Operation(summary = "新增课程笔记")
    @PostMapping("/notes")
    @PreAuthorize("@ss.hasPermission('course:record:manage')")
    public CommonResult<Long> createNote(@PathVariable("courseId") Long courseId,
                                         @Valid @RequestBody NoteReqVO req) {
        return CommonResult.success(loopService.createNote(
                courseId, currentUserId(), req.getKnowledgePointId(), req.getTitle(), req.getContent()));
    }

    @Operation(summary = "查询本人错题")
    @GetMapping("/wrong-questions")
    @PreAuthorize("@ss.hasPermission('course:record:manage')")
    public CommonResult<List<WrongQuestionDO>> listWrongQuestions(@PathVariable("courseId") Long courseId) {
        return CommonResult.success(loopService.listMyWrongQuestions(courseId, currentUserId()));
    }

    @Operation(summary = "新增错题")
    @PostMapping("/wrong-questions")
    @PreAuthorize("@ss.hasPermission('course:record:manage')")
    public CommonResult<Long> createWrongQuestion(@PathVariable("courseId") Long courseId,
                                                  @Valid @RequestBody WrongQuestionReqVO req) {
        return CommonResult.success(loopService.createWrongQuestion(
                courseId, currentUserId(), req.getKnowledgePointId(),
                req.getQuestion(), req.getWrongAnswer(), req.getCorrectAnswer(), req.getAnalysis()));
    }

    // ========== 学习计划 & 调整日志 ==========
    @Operation(summary = "查询本人学习计划")
    @GetMapping("/study-plans")
    @PreAuthorize("@ss.hasPermission('course:plan:manage')")
    public CommonResult<List<StudyPlanDO>> listPlans(@PathVariable("courseId") Long courseId) {
        return CommonResult.success(loopService.listMyStudyPlans(courseId, currentUserId()));
    }

    @Operation(summary = "创建学习计划")
    @PostMapping("/study-plans")
    @PreAuthorize("@ss.hasPermission('course:plan:manage')")
    public CommonResult<Long> createPlan(@PathVariable("courseId") Long courseId,
                                         @Valid @RequestBody StudyPlanReqVO req) {
        return CommonResult.success(loopService.createStudyPlan(
                courseId, currentUserId(), req.getTitle(), req.getGoal(), req.getAvailableHoursPerWeek()));
    }

    @Operation(summary = "提交计划调整建议（待学生确认）")
    @PostMapping("/study-plans/{planId}/adjustments")
    @PreAuthorize("@ss.hasPermission('course:plan:manage')")
    public CommonResult<Long> proposeAdjustment(@PathVariable("courseId") Long courseId,
                                                @PathVariable("planId") Long planId,
                                                @Valid @RequestBody PlanAdjustmentReqVO req) {
        return CommonResult.success(loopService.proposePlanAdjustment(
                courseId, planId, currentUserId(),
                req.getTriggerReason(), req.getBeforeSnapshot(), req.getAfterSnapshot()));
    }

    @Operation(summary = "学生确认/修改/拒绝计划调整建议")
    @PostMapping("/study-plans/adjustments/{logId}/confirm")
    @PreAuthorize("@ss.hasPermission('course:plan:manage')")
    public CommonResult<Void> confirmAdjustment(@PathVariable("courseId") Long courseId,
                                                @PathVariable("logId") Long logId,
                                                @RequestBody PlanAdjustmentConfirmReqVO req) {
        loopService.confirmPlanAdjustment(
                courseId, logId, currentUserId(), req.getDecision(), req.getModifiedAfterSnapshot());
        return CommonResult.success();
    }

    private Long currentUserId() {
        return SecurityFrameworkUtils.getLoginUser()
                .map(LoginUser::getUserId)
                .orElseThrow(() -> new ServiceException(GlobalErrorCodeConstants.UNAUTHORIZED));
    }

    @Data
    public static class KnowledgePointReqVO {
        private Long parentId;
        @NotBlank(message = "知识点名称不能为空")
        private String name;
        private String code;
        private String description;
        private Integer sort;
    }

    @Data
    public static class MaterialReqVO {
        private Long knowledgePointId;
        private Long fileId;
        @NotBlank(message = "资料标题不能为空")
        private String title;
        private String contentText;
        private String visibility;
    }

    @Data
    public static class TaskReqVO {
        private Long knowledgePointId;
        @NotBlank(message = "任务标题不能为空")
        private String title;
        private String description;
        private LocalDateTime dueTime;
    }

    @Data
    public static class SubmissionReqVO {
        private String content;
        private Long attachmentFileId;
    }

    @Data
    public static class EvaluationReqVO {
        private BigDecimal score;
        private String feedback;
    }

    @Data
    public static class NoteReqVO {
        private Long knowledgePointId;
        @NotBlank(message = "笔记标题不能为空")
        private String title;
        private String content;
    }

    @Data
    public static class WrongQuestionReqVO {
        private Long knowledgePointId;
        @NotBlank(message = "题目不能为空")
        private String question;
        private String wrongAnswer;
        private String correctAnswer;
        private String analysis;
    }

    @Data
    public static class StudyPlanReqVO {
        @NotBlank(message = "计划标题不能为空")
        private String title;
        private String goal;
        private Integer availableHoursPerWeek;
    }

    @Data
    public static class PlanAdjustmentReqVO {
        @NotBlank(message = "触发依据不能为空")
        private String triggerReason;
        private String beforeSnapshot;
        private String afterSnapshot;
    }

    @Data
    public static class PlanAdjustmentConfirmReqVO {
        private String decision;
        private String modifiedAfterSnapshot;
    }
}
