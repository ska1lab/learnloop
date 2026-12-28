package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.ai.indexing.domain.bo.RebuildIndexBO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexExcludeResultVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexJobActionVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexOverviewVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexPreviewVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagRebuildResultVO;
import cn.learnloop.system.ai.indexing.service.IRagIndexService;
import cn.learnloop.system.ai.material.domain.vo.MaterialUploadResultVO;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 教师端课程索引进度、预览、重建、任务重试/取消与失败目标排除接口（M3-E06）。
 * 所有接口同时受 @PreAuthorize 权限与 CourseAccessService 课程成员校验约束，响应禁止缓存。
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/rag-index")
@RequiredArgsConstructor
public class WebCourseRagIndexController {

    private final IRagIndexService ragIndexService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:rag:list')")
    public CommonResult<RagIndexOverviewVO> getOverview(@PathVariable("courseId") Long courseId,
                                                        HttpServletRequest request,
                                                        HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(ragIndexService.getOverview(
                actor,
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/materials/{materialId}/versions/{versionId}/preview")
    @PreAuthorize("@ss.hasPermission('course:rag:list')")
    public CommonResult<RagIndexPreviewVO> getPreview(@PathVariable("courseId") Long courseId,
                                                      @PathVariable("materialId") Long materialId,
                                                      @PathVariable("versionId") Long versionId,
                                                      HttpServletRequest request,
                                                      HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(ragIndexService.getPreview(
                actor,
                courseId,
                materialId,
                versionId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/rebuild")
    @PreAuthorize("@ss.hasPermission('course:rag:rebuild')")
    public CommonResult<RagRebuildResultVO> rebuild(@PathVariable("courseId") Long courseId,
                                                    @RequestHeader(value = "Idempotency-Key", required = false)
                                                    String idempotencyKey,
                                                    @RequestBody(required = false) RebuildIndexBO bo,
                                                    HttpServletRequest request,
                                                    HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(ragIndexService.rebuild(
                actor,
                courseId,
                bo,
                idempotencyKey,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/jobs/{jobId}/retry")
    @PreAuthorize("@ss.hasPermission('course:rag:retry')")
    public CommonResult<RagIndexJobActionVO> retryJob(@PathVariable("courseId") Long courseId,
                                                      @PathVariable("jobId") Long jobId,
                                                      HttpServletRequest request,
                                                      HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(ragIndexService.retryJob(
                actor,
                courseId,
                jobId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/jobs/{jobId}/cancel")
    @PreAuthorize("@ss.hasPermission('course:rag:cancel')")
    public CommonResult<RagIndexJobActionVO> cancelJob(@PathVariable("courseId") Long courseId,
                                                       @PathVariable("jobId") Long jobId,
                                                       HttpServletRequest request,
                                                       HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(ragIndexService.cancelJob(
                actor,
                courseId,
                jobId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/rebuild/targets/{targetId}/exclude")
    @PreAuthorize("@ss.hasPermission('course:rag:exclude')")
    public CommonResult<RagIndexExcludeResultVO> excludeTarget(@PathVariable("courseId") Long courseId,
                                                               @PathVariable("targetId") Long targetId,
                                                               HttpServletRequest request,
                                                               HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(ragIndexService.excludeTarget(
                actor,
                courseId,
                targetId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/materials/{materialId}/versions/{versionId}/restore")
    @PreAuthorize("@ss.hasPermission('course:material:replace')")
    public CommonResult<MaterialUploadResultVO> restoreVersion(@PathVariable("courseId") Long courseId,
                                                               @PathVariable("materialId") Long materialId,
                                                               @PathVariable("versionId") Long versionId,
                                                               @RequestHeader(value = "Idempotency-Key", required = false)
                                                               String idempotencyKey,
                                                               HttpServletRequest request,
                                                               HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(ragIndexService.restoreVersion(
                actor,
                courseId,
                materialId,
                versionId,
                idempotencyKey,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
