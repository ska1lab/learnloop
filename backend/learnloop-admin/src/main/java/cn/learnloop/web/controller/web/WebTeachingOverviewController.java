package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.vo.TeachingOverviewVO;
import cn.learnloop.system.course.service.lifecycle.ICourseService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 端教师工作台汇总接口（/api/web/teaching-overview）。
 */
@RestController
@RequestMapping("/api/web/teaching-overview")
@RequiredArgsConstructor
public class WebTeachingOverviewController {

    private final ICourseService courseService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:course:overview')")
    public CommonResult<TeachingOverviewVO> getOverview(HttpServletRequest request,
                                                        HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseService.getTeachingOverview(
                actor,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
