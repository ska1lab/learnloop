package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.agent.domain.bo.AgentFeedbackConfirmBO;
import cn.learnloop.system.agent.domain.bo.AgentFeedbackGenerateBO;
import cn.learnloop.system.agent.domain.vo.AgentDraftVO;
import cn.learnloop.system.agent.domain.vo.AgentFeedbackDecisionVO;
import cn.learnloop.system.agent.service.IAgentFeedbackService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * M4 MVP-02 Web 教师端单份作业反馈助手接口。
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/agent")
@RequiredArgsConstructor
public class WebCourseFeedbackAgentController {

    private final IAgentFeedbackService feedbackService;

    @PostMapping("/feedback-generations")
    @PreAuthorize("@ss.hasPermission('course:agent:feedback:generate') and @ss.hasPermission('course:task:grade')")
    public CommonResult<AgentDraftVO> generateFeedbackDraft(@PathVariable("courseId") Long courseId,
                                                            @Valid @RequestBody(required = false) AgentFeedbackGenerateBO bo,
                                                            HttpServletRequest request,
                                                            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(feedbackService.generateFeedbackDraft(
                actor, courseId, bo,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/feedback-drafts/{draftId}/confirm")
    @PreAuthorize("@ss.hasPermission('course:agent:feedback:generate') and @ss.hasPermission('course:task:grade')")
    public CommonResult<AgentFeedbackDecisionVO> confirmFeedbackDraft(@PathVariable("courseId") Long courseId,
                                                                      @PathVariable("draftId") Long draftId,
                                                                      @Valid @RequestBody(required = false) AgentFeedbackConfirmBO bo,
                                                                      HttpServletRequest request,
                                                                      HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(feedbackService.confirmFeedbackDraft(
                actor, courseId, draftId, bo,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/feedback-drafts/{draftId}/reject")
    @PreAuthorize("@ss.hasPermission('course:agent:feedback:generate')")
    public CommonResult<AgentFeedbackDecisionVO> rejectFeedbackDraft(@PathVariable("courseId") Long courseId,
                                                                     @PathVariable("draftId") Long draftId,
                                                                     HttpServletRequest request,
                                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(feedbackService.rejectFeedbackDraft(
                actor, courseId, draftId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/feedback-drafts/{draftId}/regenerate")
    @PreAuthorize("@ss.hasPermission('course:agent:feedback:generate') and @ss.hasPermission('course:task:grade')")
    public CommonResult<AgentDraftVO> regenerateFeedbackDraft(@PathVariable("courseId") Long courseId,
                                                              @PathVariable("draftId") Long draftId,
                                                              HttpServletRequest request,
                                                              HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(feedbackService.regenerateFeedbackDraft(
                actor, courseId, draftId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }
}
