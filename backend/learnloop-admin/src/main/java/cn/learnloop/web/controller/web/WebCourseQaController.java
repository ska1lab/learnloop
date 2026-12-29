package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.ai.qa.domain.bo.CourseQaQualityQueryBO;
import cn.learnloop.system.ai.qa.domain.bo.QaAskBO;
import cn.learnloop.system.ai.qa.domain.bo.QaConversationQueryBO;
import cn.learnloop.system.ai.qa.domain.bo.QaCreateConversationBO;
import cn.learnloop.system.ai.qa.domain.bo.QaFeedbackSubmitBO;
import cn.learnloop.system.ai.qa.domain.bo.QaRenameConversationBO;
import cn.learnloop.system.ai.qa.domain.bo.QaRetrievalTestBO;
import cn.learnloop.system.ai.qa.domain.vo.CourseQaQualityVO;
import cn.learnloop.system.ai.qa.domain.vo.QaCitationDetailVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationDetailVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationStartVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationSummaryVO;
import cn.learnloop.system.ai.qa.domain.vo.QaFeedbackVO;
import cn.learnloop.system.ai.qa.domain.vo.QaRetrievalTestVO;
import cn.learnloop.system.ai.qa.domain.vo.QaTurnVO;
import cn.learnloop.system.ai.qa.service.ICourseQaQualityService;
import cn.learnloop.system.ai.qa.service.IQaService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 教师/成员课程问答与教师纯检索诊断接口（M3-E07）。
 * 所有接口同时受 @PreAuthorize 具体权限与 CourseAccessService 课程成员校验约束，响应禁止缓存。
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}")
@RequiredArgsConstructor
public class WebCourseQaController {

    private final IQaService qaService;
    private final ICourseQaQualityService qualityService;

    @GetMapping("/conversations")
    @PreAuthorize("@ss.hasPermission('course:qa:list')")
    public CommonResult<PageResult<QaConversationSummaryVO>> listConversations(
            @PathVariable("courseId") Long courseId,
            QaConversationQueryBO query,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(qaService.listConversations(
                actor, courseId, query,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/conversations")
    @PreAuthorize("@ss.hasPermission('course:qa:ask')")
    public CommonResult<QaConversationStartVO> createConversation(
            @PathVariable("courseId") Long courseId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) QaCreateConversationBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(qaService.createConversation(
                actor, courseId, bo, idempotencyKey,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @GetMapping("/conversations/{conversationId}")
    @PreAuthorize("@ss.hasPermission('course:qa:query')")
    public CommonResult<QaConversationDetailVO> getConversation(
            @PathVariable("courseId") Long courseId,
            @PathVariable("conversationId") Long conversationId,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(qaService.getConversation(
                actor, courseId, conversationId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PatchMapping("/conversations/{conversationId}")
    @PreAuthorize("@ss.hasPermission('course:qa:update')")
    public CommonResult<QaConversationSummaryVO> renameConversation(
            @PathVariable("courseId") Long courseId,
            @PathVariable("conversationId") Long conversationId,
            @RequestBody(required = false) QaRenameConversationBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(qaService.renameConversation(
                actor, courseId, conversationId, bo,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @DeleteMapping("/conversations/{conversationId}")
    @PreAuthorize("@ss.hasPermission('course:qa:delete')")
    public CommonResult<Void> deleteConversation(
            @PathVariable("courseId") Long courseId,
            @PathVariable("conversationId") Long conversationId,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        qaService.deleteConversation(
                actor, courseId, conversationId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI());
        return CommonResult.success();
    }

    @PostMapping("/conversations/{conversationId}/turns")
    @PreAuthorize("@ss.hasPermission('course:qa:ask')")
    public CommonResult<QaTurnVO> submitTurn(
            @PathVariable("courseId") Long courseId,
            @PathVariable("conversationId") Long conversationId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            @RequestBody(required = false) QaAskBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(qaService.submitTurn(
                actor, courseId, conversationId, bo, idempotencyKey,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @GetMapping("/conversations/{conversationId}/turns/{turnId}")
    @PreAuthorize("@ss.hasPermission('course:qa:query')")
    public CommonResult<QaTurnVO> getTurn(
            @PathVariable("courseId") Long courseId,
            @PathVariable("conversationId") Long conversationId,
            @PathVariable("turnId") Long turnId,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(qaService.getTurn(
                actor, courseId, conversationId, turnId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/conversations/{conversationId}/turns/{turnId}/cancel")
    @PreAuthorize("@ss.hasPermission('course:qa:cancel')")
    public CommonResult<QaTurnVO> cancelTurn(
            @PathVariable("courseId") Long courseId,
            @PathVariable("conversationId") Long conversationId,
            @PathVariable("turnId") Long turnId,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(qaService.cancelTurn(
                actor, courseId, conversationId, turnId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @GetMapping("/conversations/{conversationId}/turns/{turnId}/citations/{citationId}")
    @PreAuthorize("@ss.hasPermission('course:qa:query')")
    public CommonResult<QaCitationDetailVO> getCitation(
            @PathVariable("courseId") Long courseId,
            @PathVariable("conversationId") Long conversationId,
            @PathVariable("turnId") Long turnId,
            @PathVariable("citationId") Long citationId,
            @RequestParam(value = "expand", required = false) String expand,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(qaService.getCitation(
                actor, courseId, conversationId, turnId, citationId, expand,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/retrieval-tests")
    @PreAuthorize("@ss.hasPermission('course:rag:test')")
    public CommonResult<QaRetrievalTestVO> runRetrievalTest(
            @PathVariable("courseId") Long courseId,
            @RequestBody(required = false) QaRetrievalTestBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(qaService.runRetrievalTest(
                actor, courseId, bo,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PutMapping("/conversations/{conversationId}/turns/{turnId}/feedback")
    @PreAuthorize("@ss.hasPermission('course:qa:feedback')")
    public CommonResult<QaFeedbackVO> submitFeedback(
            @PathVariable("courseId") Long courseId,
            @PathVariable("conversationId") Long conversationId,
            @PathVariable("turnId") Long turnId,
            @RequestBody(required = false) QaFeedbackSubmitBO bo,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(qaService.submitFeedback(
                actor, courseId, conversationId, turnId, bo,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @DeleteMapping("/conversations/{conversationId}/turns/{turnId}/feedback")
    @PreAuthorize("@ss.hasPermission('course:qa:feedback')")
    public CommonResult<Void> withdrawFeedback(
            @PathVariable("courseId") Long courseId,
            @PathVariable("conversationId") Long conversationId,
            @PathVariable("turnId") Long turnId,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        qaService.withdrawFeedback(
                actor, courseId, conversationId, turnId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI());
        return CommonResult.success();
    }

    @GetMapping("/qa-quality")
    @PreAuthorize("@ss.hasPermission('course:qa:quality')")
    public CommonResult<CourseQaQualityVO> getCourseQuality(
            @PathVariable("courseId") Long courseId,
            CourseQaQualityQueryBO query,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(qualityService.getCourseQuality(
                actor, courseId, query,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }
}
