package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.agent.domain.bo.AgentDraftConfirmBO;
import cn.learnloop.system.agent.domain.bo.AgentTaskGenerateBO;
import cn.learnloop.system.agent.domain.vo.AgentDraftDecisionVO;
import cn.learnloop.system.agent.domain.vo.AgentDraftVO;
import cn.learnloop.system.agent.service.IAgentService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 教师端助手接口（M4 MVP-01：按知识点生成任务草案并人工确认/拒绝/重新生成）。
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/agent")
@RequiredArgsConstructor
public class WebCourseAgentController {

    private final IAgentService agentService;

    @PostMapping("/task-generations")
    @PreAuthorize("@ss.hasPermission('course:agent:task:generate')")
    public CommonResult<AgentDraftVO> generateTaskDraft(@PathVariable("courseId") Long courseId,
                                                        @Valid @RequestBody(required = false) AgentTaskGenerateBO bo,
                                                        HttpServletRequest request,
                                                        HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(agentService.generateTaskDraft(
                actor, courseId, bo,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/drafts/{draftId}/confirm")
    @PreAuthorize("@ss.hasPermission('course:agent:task:generate') and @ss.hasPermission('course:task:create')")
    public CommonResult<AgentDraftDecisionVO> confirmDraft(@PathVariable("courseId") Long courseId,
                                                           @PathVariable("draftId") Long draftId,
                                                           @Valid @RequestBody(required = false) AgentDraftConfirmBO bo,
                                                           HttpServletRequest request,
                                                           HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(agentService.confirmDraft(
                actor, courseId, draftId, bo,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/drafts/{draftId}/reject")
    @PreAuthorize("@ss.hasPermission('course:agent:task:generate')")
    public CommonResult<AgentDraftDecisionVO> rejectDraft(@PathVariable("courseId") Long courseId,
                                                          @PathVariable("draftId") Long draftId,
                                                          HttpServletRequest request,
                                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(agentService.rejectDraft(
                actor, courseId, draftId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/drafts/{draftId}/regenerate")
    @PreAuthorize("@ss.hasPermission('course:agent:task:generate')")
    public CommonResult<AgentDraftVO> regenerateTaskDraft(@PathVariable("courseId") Long courseId,
                                                          @PathVariable("draftId") Long draftId,
                                                          HttpServletRequest request,
                                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(agentService.regenerateTaskDraft(
                actor, courseId, draftId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }
}
