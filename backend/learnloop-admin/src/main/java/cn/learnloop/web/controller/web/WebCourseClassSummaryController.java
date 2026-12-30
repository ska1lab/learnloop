package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.agent.summary.IClassSummaryAgentService;
import cn.learnloop.system.agent.summary.IClassSummaryAgentService.ClassSummaryDecisionVO;
import cn.learnloop.system.agent.summary.IClassSummaryAgentService.ClassSummaryDraftVO;
import cn.learnloop.system.agent.summary.IClassSummaryAgentService.ClassSummaryStateVO;
import cn.learnloop.system.agent.summary.IClassSummaryAgentService.ConfirmBO;
import cn.learnloop.system.agent.summary.SummaryRequest;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 教师端班级学情摘要助手（M4 MVP-05）。
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/agent")
@RequiredArgsConstructor
public class WebCourseClassSummaryController {

    private static final String PERMISSIONS =
            "@ss.hasPermission('course:agent:summary:generate') and @ss.hasPermission('course:analytics:query')";

    private final IClassSummaryAgentService summaryService;

    private SummaryRequest context(Long courseId, HttpServletRequest request, HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        return new SummaryRequest(
                SecurityFrameworkUtils.getLoginUser().orElse(null),
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI());
    }

    @GetMapping("/class-summary")
    @PreAuthorize(PERMISSIONS)
    public CommonResult<ClassSummaryStateVO> state(@PathVariable("courseId") Long courseId,
                                                   HttpServletRequest request,
                                                   HttpServletResponse response) {
        return CommonResult.success(summaryService.state(context(courseId, request, response)));
    }

    @PostMapping("/class-summary-generations")
    @PreAuthorize(PERMISSIONS)
    public CommonResult<ClassSummaryDraftVO> generate(@PathVariable("courseId") Long courseId,
                                                      HttpServletRequest request,
                                                      HttpServletResponse response) {
        return CommonResult.success(summaryService.generate(context(courseId, request, response)));
    }

    @PostMapping("/class-summary-drafts/{draftId}/confirm")
    @PreAuthorize(PERMISSIONS)
    public CommonResult<ClassSummaryDecisionVO> confirm(@PathVariable("courseId") Long courseId,
                                                        @PathVariable("draftId") Long draftId,
                                                        @Valid @RequestBody ConfirmBO body,
                                                        HttpServletRequest request,
                                                        HttpServletResponse response) {
        return CommonResult.success(summaryService.confirm(
                context(courseId, request, response), draftId, body));
    }

    @PostMapping("/class-summary-drafts/{draftId}/reject")
    @PreAuthorize(PERMISSIONS)
    public CommonResult<ClassSummaryDecisionVO> reject(@PathVariable("courseId") Long courseId,
                                                       @PathVariable("draftId") Long draftId,
                                                       HttpServletRequest request,
                                                       HttpServletResponse response) {
        return CommonResult.success(summaryService.reject(
                context(courseId, request, response), draftId));
    }

    @PostMapping("/class-summary-drafts/{draftId}/regenerate")
    @PreAuthorize(PERMISSIONS)
    public CommonResult<ClassSummaryDraftVO> regenerate(@PathVariable("courseId") Long courseId,
                                                        @PathVariable("draftId") Long draftId,
                                                        HttpServletRequest request,
                                                        HttpServletResponse response) {
        return CommonResult.success(summaryService.regenerate(
                context(courseId, request, response), draftId));
    }
}
