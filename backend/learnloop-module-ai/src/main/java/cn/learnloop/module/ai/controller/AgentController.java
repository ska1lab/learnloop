package cn.learnloop.module.ai.controller;

import cn.learnloop.framework.common.exception.ServiceException;
import cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.framework.security.core.SecurityFrameworkUtils;
import cn.learnloop.module.ai.dal.dataobject.AiAgentDraftDO;
import cn.learnloop.module.ai.service.agent.AgentWorkflowService;
import cn.learnloop.module.ai.service.rag.RagQaService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@Tag(name = "师生 Agent 与人工确认")
@RestController
@RequestMapping("/api/ai/courses/{courseId}/agents")
public class AgentController {

    private final AgentWorkflowService agentWorkflowService;

    public AgentController(AgentWorkflowService agentWorkflowService) {
        this.agentWorkflowService = agentWorkflowService;
    }

    @Operation(summary = "TeacherAgent 创建草案（待教师人工确认）")
    @PostMapping("/teacher/drafts")
    @PreAuthorize("@ss.hasPermission('ai:agent:teacher')")
    public CommonResult<AiAgentDraftDO> createTeacherDraft(@PathVariable("courseId") Long courseId,
                                                           @Valid @RequestBody TeacherDraftReqVO req) {
        return CommonResult.success(agentWorkflowService.createTeacherDraft(
                courseId, currentUserId(), req.getDraftType(), req.getTargetRefId(), req.getTitle(), req.getDraftPayload()));
    }

    @Operation(summary = "StudentAgent 课程资料问答（附引用）")
    @PostMapping("/student/ask")
    @PreAuthorize("@ss.hasPermission('ai:agent:student')")
    public CommonResult<RagQaService.RagAnswerResp> studentAsk(@PathVariable("courseId") Long courseId,
                                                               @Valid @RequestBody RagController.AskReqVO req) {
        return CommonResult.success(agentWorkflowService.studentAsk(courseId, currentUserId(), req.getQuestion()));
    }

    @Operation(summary = "StudentAgent 创建学习计划调整草案（待学生人工确认）")
    @PostMapping("/student/plan-adjustments")
    @PreAuthorize("@ss.hasPermission('ai:agent:student')")
    public CommonResult<AiAgentDraftDO> createPlanAdjustment(@PathVariable("courseId") Long courseId,
                                                             @Valid @RequestBody StudentPlanDraftReqVO req) {
        return CommonResult.success(agentWorkflowService.createStudentPlanAdjustmentDraft(
                courseId, currentUserId(), req.getPlanId(), req.getTitle(), req.getDraftPayload()));
    }

    @Operation(summary = "查询课程 Agent 草案列表")
    @GetMapping("/drafts")
    @PreAuthorize("@ss.hasPermission('ai:agent:confirm')")
    public CommonResult<List<AiAgentDraftDO>> listDrafts(@PathVariable("courseId") Long courseId) {
        return CommonResult.success(agentWorkflowService.listDrafts(courseId, currentUserId()));
    }

    @Operation(summary = "人工确认/编辑后采纳/拒绝 Agent 草案")
    @PostMapping("/drafts/{draftId}/confirm")
    @PreAuthorize("@ss.hasPermission('ai:agent:confirm')")
    public CommonResult<AiAgentDraftDO> confirmDraft(@PathVariable("courseId") Long courseId,
                                                     @PathVariable("draftId") Long draftId,
                                                     @RequestBody ConfirmDraftReqVO req) {
        return CommonResult.success(agentWorkflowService.confirmDraft(
                courseId, draftId, currentUserId(), req.getDecision(), req.getModifiedPayload()));
    }

    private Long currentUserId() {
        return SecurityFrameworkUtils.getLoginUser()
                .map(LoginUser::getUserId)
                .orElseThrow(() -> new ServiceException(GlobalErrorCodeConstants.UNAUTHORIZED));
    }

    @Data
    public static class TeacherDraftReqVO {
        @NotBlank(message = "草案类型不能为空")
        private String draftType;
        private Long targetRefId;
        private String title;
        @NotBlank(message = "草案内容不能为空")
        private String draftPayload;
    }

    @Data
    public static class StudentPlanDraftReqVO {
        private Long planId;
        private String title;
        @NotBlank(message = "调整建议内容不能为空")
        private String draftPayload;
    }

    @Data
    public static class ConfirmDraftReqVO {
        private String decision;
        private String modifiedPayload;
    }
}
