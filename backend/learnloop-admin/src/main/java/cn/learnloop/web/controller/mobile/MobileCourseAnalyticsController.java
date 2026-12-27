package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.analytics.AnalyticsTrendVO;
import cn.learnloop.system.course.domain.analytics.MobileCourseAnalyticsVO;
import cn.learnloop.system.course.service.analytics.IMobileCourseAnalyticsService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mobile H5 学生本人学习概览接口（/api/mobile/courses/{courseId}/analytics/me，Issue #80）。
 * <p>不接受 {@code studentId} 参数，学生身份仅来自登录会话。</p>
 */
@RestController
@Validated
@RequestMapping("/api/mobile/courses/{courseId}/analytics")
@RequiredArgsConstructor
public class MobileCourseAnalyticsController {

    private final IMobileCourseAnalyticsService mobileCourseAnalyticsService;

    @GetMapping("/me")
    @PreAuthorize("@ss.hasPermission('course:analytics:me')")
    public CommonResult<MobileCourseAnalyticsVO> getMyAnalytics(@PathVariable("courseId") Long courseId,
                                                                HttpServletRequest request,
                                                                HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileCourseAnalyticsService.getMyAnalytics(
                actor,
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/me/trend")
    @PreAuthorize("@ss.hasPermission('course:analytics:me')")
    public CommonResult<AnalyticsTrendVO> getMyTrend(@PathVariable("courseId") Long courseId,
                                                     @RequestParam(name = "range", required = false) String range,
                                                     @RequestParam(name = "from", required = false) String from,
                                                     @RequestParam(name = "to", required = false) String to,
                                                     HttpServletRequest request,
                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileCourseAnalyticsService.getMyTrend(
                actor,
                courseId,
                range,
                from,
                to,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}