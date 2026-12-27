package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTrendVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsAttentionVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsExportBO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsOverviewVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentDetailVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentPageVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshotListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsTaskPageVO;
import cn.learnloop.system.course.service.analytics.AnalyticsExportResult;
import cn.learnloop.system.course.service.analytics.AnalyticsExportService;
import cn.learnloop.system.course.service.analytics.ICourseAnalyticsService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * Web 端课程实时学情统计接口（/api/web/courses/{courseId}/analytics，Issue #80）。
 * <p>仅课程负责人/协作教师可访问；每个响应都带 source/asOf/metricVersion 元数据。</p>
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/analytics")
@RequiredArgsConstructor
public class WebCourseAnalyticsController {

    private static final String XLSX_CONTENT_TYPE =
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet";

    private final ICourseAnalyticsService courseAnalyticsService;
    private final AnalyticsExportService analyticsExportService;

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
    @GetMapping("/trend")
    @PreAuthorize("@ss.hasPermission('course:analytics:query')")
    public CommonResult<AnalyticsTrendVO> getTrend(@PathVariable("courseId") Long courseId,
                                                   @RequestParam(name = "snapshotId", required = false) Long snapshotId,
                                                   @RequestParam(name = "range", required = false) String range,
                                                   @RequestParam(name = "from", required = false) String from,
                                                   @RequestParam(name = "to", required = false) String to,
                                                   HttpServletRequest request,
                                                   HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseAnalyticsService.getTrend(
                actor,
                courseId,
                snapshotId,
                range,
                from,
                to,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/attention")
    @PreAuthorize("@ss.hasPermission('course:analytics:query')")
    public CommonResult<CourseAnalyticsAttentionVO> getAttention(@PathVariable("courseId") Long courseId,
                                                                 @RequestParam(name = "snapshotId", required = false) Long snapshotId,
                                                                 HttpServletRequest request,
                                                                 HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseAnalyticsService.getAttention(
                actor,
                courseId,
                snapshotId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/export")
    @PreAuthorize("@ss.hasPermission('course:analytics:export') and @ss.hasPermission('course:analytics:query')")
    public void export(@PathVariable("courseId") Long courseId,
                       @RequestBody(required = false) CourseAnalyticsExportBO body,
                       HttpServletRequest request,
                       HttpServletResponse response) throws IOException {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        AnalyticsExportResult file = analyticsExportService.export(
                actor,
                courseId,
                body,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        // 仅在读取、生成工作簿与独立审计全部成功后，才设置 XLSX 响应头并写出字节。
        response.setStatus(HttpServletResponse.SC_OK);
        response.setContentType(XLSX_CONTENT_TYPE);
        response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                "attachment; filename=\"" + file.fileName() + "\"");
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setContentLength(file.bytes().length);
        response.getOutputStream().write(file.bytes());
    }
}