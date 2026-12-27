package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskPageQueryBO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsOverviewVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentDetailVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentPageVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshotListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsTaskPageVO;
import cn.learnloop.system.course.service.analytics.ICourseAnalyticsService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 端课程实时学情统计接口（/api/web/courses/{courseId}/analytics，Issue #80）。
 * <p>仅课程负责人/协作教师可访问；每个响应都带 source/asOf/metricVersion 元数据。</p>
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/analytics")
@RequiredArgsConstructor
public class WebCourseAnalyticsController {

    private final ICourseAnalyticsService courseAnalyticsService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:analytics:query')")
    public CommonResult<CourseAnalyticsOverviewVO> getOverview(@PathVariable("courseId") Long courseId,
                                                               @RequestParam(name = "snapshotId", required = false) Long snapshotId,
                                                               HttpServletRequest request,
                                                               HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseAnalyticsService.getOverview(
                actor,
                courseId,
                snapshotId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/tasks")
    @PreAuthorize("@ss.hasPermission('course:analytics:query')")
    public CommonResult<CourseAnalyticsTaskPageVO> pageTasks(@PathVariable("courseId") Long courseId,
                                                             @RequestParam(name = "snapshotId", required = false) Long snapshotId,
                                                             @Valid AnalyticsTaskPageQueryBO query,
                                                             HttpServletRequest request,
                                                             HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseAnalyticsService.pageTasks(
                actor,
                courseId,
                snapshotId,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/students")
    @PreAuthorize("@ss.hasPermission('course:analytics:query')")
    public CommonResult<CourseAnalyticsStudentPageVO> pageStudents(@PathVariable("courseId") Long courseId,
                                                                   @RequestParam(name = "snapshotId", required = false) Long snapshotId,
                                                                   @Valid AnalyticsStudentPageQueryBO query,
                                                                   HttpServletRequest request,
                                                                   HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseAnalyticsService.pageStudents(
                actor,
                courseId,
                snapshotId,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/students/{userId}")
    @PreAuthorize("@ss.hasPermission('course:analytics:query')")
    public CommonResult<CourseAnalyticsStudentDetailVO> getStudentDetail(@PathVariable("courseId") Long courseId,
                                                                         @PathVariable("userId") Long userId,
                                                                         @RequestParam(name = "snapshotId", required = false) Long snapshotId,
                                                                         HttpServletRequest request,
                                                                         HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseAnalyticsService.getStudentDetail(
                actor,
                courseId,
                userId,
                snapshotId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/knowledge-points")
    @PreAuthorize("@ss.hasPermission('course:analytics:query')")
    public CommonResult<CourseAnalyticsKnowledgeListVO> listKnowledgePoints(@PathVariable("courseId") Long courseId,
                                                                            @RequestParam(name = "snapshotId", required = false) Long snapshotId,
                                                                            HttpServletRequest request,
                                                                            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseAnalyticsService.listKnowledgePoints(
                actor,
                courseId,
                snapshotId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/snapshots")
    @PreAuthorize("@ss.hasPermission('course:analytics:query')")
    public CommonResult<CourseAnalyticsSnapshotListVO> listSnapshots(@PathVariable("courseId") Long courseId,
                                                                     HttpServletRequest request,
                                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseAnalyticsService.listSnapshots(
                actor,
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
