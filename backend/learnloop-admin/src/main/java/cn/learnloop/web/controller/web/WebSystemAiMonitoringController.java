package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.ai.monitoring.domain.vo.AiAdminRebuildResultVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiRuntimeOverviewVO;
import cn.learnloop.system.ai.monitoring.service.IAiMonitoringService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 端独立管理员 AI 运行概览与维护性重建接口（/api/web/system/ai-monitoring）。
 * 所有接口同时受 @PreAuthorize 与 ManagementScopeGuard.requireIndependentAdminScope 约束，响应禁止缓存。
 */
@RestController
@RequestMapping("/api/web/system/ai-monitoring")
@RequiredArgsConstructor
public class WebSystemAiMonitoringController {

    private final IAiMonitoringService monitoringService;

    @GetMapping("/overview")
    @PreAuthorize("@ss.hasPermission('system:ai-monitoring:query')")
    public CommonResult<AiRuntimeOverviewVO> getOverview(
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(monitoringService.getRuntimeOverview(
                actor, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/courses/{courseId}/rebuild")
    @PreAuthorize("@ss.hasPermission('system:ai-monitoring:rebuild')")
    public CommonResult<AiAdminRebuildResultVO> rebuildCourse(
            @PathVariable("courseId") Long courseId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            HttpServletRequest request,
            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(monitoringService.triggerCourseRebuild(
                actor, courseId, idempotencyKey,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }
}
