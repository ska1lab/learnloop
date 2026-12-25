package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.bo.CoursePageQueryBO;
import cn.learnloop.system.course.domain.bo.CourseVersionBO;
import cn.learnloop.system.course.domain.bo.CreateCourseBO;
import cn.learnloop.system.course.domain.bo.UpdateCourseBO;
import cn.learnloop.system.course.domain.vo.CourseCardVO;
import cn.learnloop.system.course.domain.vo.CourseDetailVO;
import cn.learnloop.system.course.service.lifecycle.ICourseService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 端课程管理与生命周期接口（/api/web/courses）。
 */
@RestController
@Validated
@RequestMapping("/api/web/courses")
@RequiredArgsConstructor
public class WebCourseController {

    private final ICourseService courseService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:course:list')")
    public CommonResult<PageResult<CourseCardVO>> pageCourses(@Valid CoursePageQueryBO query,
                                                              HttpServletRequest request,
                                                              HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseService.pageTeacherCourses(
                actor,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping
    @PreAuthorize("@ss.hasPermission('course:course:create')")
    public CommonResult<CourseDetailVO> createCourse(@Valid @RequestBody CreateCourseBO bo,
                                                     @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                     HttpServletRequest request,
                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseService.createCourse(
                actor,
                bo,
                idempotencyKey,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{courseId}")
    @PreAuthorize("@ss.hasPermission('course:course:query')")
    public CommonResult<CourseDetailVO> getCourseDetail(@PathVariable("courseId") Long courseId,
                                                        HttpServletRequest request,
                                                        HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseService.getCourseDetail(
                actor,
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PatchMapping("/{courseId}")
    @PreAuthorize("@ss.hasPermission('course:course:update')")
    public CommonResult<CourseDetailVO> updateCourse(@PathVariable("courseId") Long courseId,
                                                     @Valid @RequestBody UpdateCourseBO bo,
                                                     HttpServletRequest request,
                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseService.updateCourse(
                actor,
                courseId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{courseId}/open")
    @PreAuthorize("@ss.hasPermission('course:course:open')")
    public CommonResult<CourseDetailVO> openCourse(@PathVariable("courseId") Long courseId,
                                                   @Valid @RequestBody CourseVersionBO bo,
                                                   HttpServletRequest request,
                                                   HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseService.openCourse(
                actor,
                courseId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{courseId}/archive")
    @PreAuthorize("@ss.hasPermission('course:course:archive')")
    public CommonResult<CourseDetailVO> archiveCourse(@PathVariable("courseId") Long courseId,
                                                      @Valid @RequestBody CourseVersionBO bo,
                                                      HttpServletRequest request,
                                                      HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseService.archiveCourse(
                actor,
                courseId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{courseId}/restore")
    @PreAuthorize("@ss.hasPermission('course:course:restore')")
    public CommonResult<CourseDetailVO> restoreCourse(@PathVariable("courseId") Long courseId,
                                                      @Valid @RequestBody CourseVersionBO bo,
                                                      HttpServletRequest request,
                                                      HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseService.restoreCourse(
                actor,
                courseId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @DeleteMapping("/{courseId}")
    @PreAuthorize("@ss.hasPermission('course:course:delete')")
    public CommonResult<Void> deleteCourse(@PathVariable("courseId") Long courseId,
                                           @RequestParam("version") @Min(value = 1, message = "version 必须为正整数") Integer version,
                                           HttpServletRequest request,
                                           HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        courseService.deleteCourse(
                actor,
                courseId,
                version,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success(null);
    }
}
