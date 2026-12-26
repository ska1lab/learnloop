package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.task.CourseTaskDetailVO;
import cn.learnloop.system.course.domain.task.CourseTaskListItemVO;
import cn.learnloop.system.course.domain.task.CourseTaskPageQueryBO;
import cn.learnloop.system.course.domain.task.CourseTaskProgressQueryBO;
import cn.learnloop.system.course.domain.task.CourseTaskProgressVO;
import cn.learnloop.system.course.domain.task.CourseTaskPublishPreviewVO;
import cn.learnloop.system.course.domain.task.CreateCourseTaskBO;
import cn.learnloop.system.course.domain.task.PublishCourseTaskBO;
import cn.learnloop.system.course.domain.task.UpdateCourseTaskBO;
import cn.learnloop.system.course.domain.task.WithdrawCourseTaskBO;
import cn.learnloop.system.course.service.task.ICourseTaskService;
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
 * Web 端课程教学任务接口（/api/web/courses/{courseId}/tasks）。
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/tasks")
@RequiredArgsConstructor
public class WebCourseTaskController {

    private final ICourseTaskService courseTaskService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:task:list')")
    public CommonResult<PageResult<CourseTaskListItemVO>> pageTasks(@PathVariable("courseId") Long courseId,
                                                                    @Valid CourseTaskPageQueryBO query,
                                                                    HttpServletRequest request,
                                                                    HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseTaskService.pageTasks(
                actor,
                courseId,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{taskId}")
    @PreAuthorize("@ss.hasPermission('course:task:query')")
    public CommonResult<CourseTaskDetailVO> getTaskDetail(@PathVariable("courseId") Long courseId,
                                                          @PathVariable("taskId") Long taskId,
                                                          HttpServletRequest request,
                                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseTaskService.getTaskDetail(
                actor,
                courseId,
                taskId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping
    @PreAuthorize("@ss.hasPermission('course:task:create')")
    public CommonResult<CourseTaskDetailVO> createDraft(@PathVariable("courseId") Long courseId,
                                                        @Valid @RequestBody CreateCourseTaskBO bo,
                                                        @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                        HttpServletRequest request,
                                                        HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseTaskService.createDraft(
                actor,
                courseId,
                bo,
                idempotencyKey,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PatchMapping("/{taskId}")
    @PreAuthorize("@ss.hasPermission('course:task:update')")
    public CommonResult<CourseTaskDetailVO> updateDraft(@PathVariable("courseId") Long courseId,
                                                        @PathVariable("taskId") Long taskId,
                                                        @Valid @RequestBody UpdateCourseTaskBO bo,
                                                        HttpServletRequest request,
                                                        HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseTaskService.updateDraft(
                actor,
                courseId,
                taskId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @DeleteMapping("/{taskId}")
    @PreAuthorize("@ss.hasPermission('course:task:delete')")
    public CommonResult<Void> deleteDraft(@PathVariable("courseId") Long courseId,
                                          @PathVariable("taskId") Long taskId,
                                          @RequestParam("version") @Min(value = 1, message = "version 必须为正整数") Integer version,
                                          HttpServletRequest request,
                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        courseTaskService.deleteDraft(
                actor,
                courseId,
                taskId,
                version,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success(null);
    }

    @GetMapping("/{taskId}/publish-preview")
    @PreAuthorize("@ss.hasPermission('course:task:query')")
    public CommonResult<CourseTaskPublishPreviewVO> getPublishPreview(@PathVariable("courseId") Long courseId,
                                                                      @PathVariable("taskId") Long taskId,
                                                                      HttpServletRequest request,
                                                                      HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseTaskService.getPublishPreview(
                actor,
                courseId,
                taskId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{taskId}/publish")
    @PreAuthorize("@ss.hasPermission('course:task:publish')")
    public CommonResult<CourseTaskDetailVO> publishTask(@PathVariable("courseId") Long courseId,
                                                        @PathVariable("taskId") Long taskId,
                                                        @Valid @RequestBody PublishCourseTaskBO bo,
                                                        HttpServletRequest request,
                                                        HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseTaskService.publishTask(
                actor,
                courseId,
                taskId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{taskId}/withdraw")
    @PreAuthorize("@ss.hasPermission('course:task:withdraw')")
    public CommonResult<CourseTaskDetailVO> withdrawTask(@PathVariable("courseId") Long courseId,
                                                         @PathVariable("taskId") Long taskId,
                                                         @Valid @RequestBody WithdrawCourseTaskBO bo,
                                                         HttpServletRequest request,
                                                         HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseTaskService.withdrawTask(
                actor,
                courseId,
                taskId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{taskId}/copy")
    @PreAuthorize("@ss.hasPermission('course:task:create')")
    public CommonResult<CourseTaskDetailVO> copyTask(@PathVariable("courseId") Long courseId,
                                                     @PathVariable("taskId") Long taskId,
                                                     @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                     HttpServletRequest request,
                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseTaskService.copyTask(
                actor,
                courseId,
                taskId,
                idempotencyKey,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{taskId}/progress")
    @PreAuthorize("@ss.hasPermission('course:task:progress')")
    public CommonResult<CourseTaskProgressVO> getTaskProgress(@PathVariable("courseId") Long courseId,
                                                              @PathVariable("taskId") Long taskId,
                                                              @Valid CourseTaskProgressQueryBO query,
                                                              HttpServletRequest request,
                                                              HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseTaskService.getTaskProgress(
                actor,
                courseId,
                taskId,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
