package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.mobile.MobileCourseCardVO;
import cn.learnloop.system.course.domain.mobile.MobileCourseDetailVO;
import cn.learnloop.system.course.domain.mobile.MobileCoursePageQueryBO;
import cn.learnloop.system.course.service.mobile.IMobileCourseService;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mobile H5 学生端课程列表、详情与退课接口（/api/mobile/courses，Issue #73 独占）。
 */
@RestController
@Validated
@RequestMapping("/api/mobile/courses")
@RequiredArgsConstructor
public class MobileCourseController {

    private final IMobileCourseService mobileCourseService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:course:list')")
    public CommonResult<PageResult<MobileCourseCardVO>> pageMyCourses(@Valid MobileCoursePageQueryBO query,
                                                                      HttpServletRequest request,
                                                                      HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileCourseService.pageMyCourses(
                actor,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{courseId}")
    @PreAuthorize("@ss.hasPermission('course:course:query')")
    public CommonResult<MobileCourseDetailVO> getMyCourseDetail(@PathVariable("courseId") Long courseId,
                                                                HttpServletRequest request,
                                                                HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileCourseService.getMyCourseDetail(
                actor,
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{courseId}/leave")
    @PreAuthorize("@ss.hasPermission('course:member:leave')")
    public CommonResult<Void> leaveCourse(@PathVariable("courseId") Long courseId,
                                          HttpServletRequest request,
                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        mobileCourseService.leaveCourse(
                actor,
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success(null);
    }
}
