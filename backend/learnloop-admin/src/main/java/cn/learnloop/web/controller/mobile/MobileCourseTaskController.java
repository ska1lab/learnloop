package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.task.MobileTaskCompletionBO;
import cn.learnloop.system.course.domain.task.MobileTaskDetailVO;
import cn.learnloop.system.course.domain.task.MobileTaskListVO;
import cn.learnloop.system.course.domain.task.MobileTaskProgressEventListVO;
import cn.learnloop.system.course.domain.task.MobileTaskProgressVO;
import cn.learnloop.system.course.domain.task.MobileTaskSubmissionBO;
import cn.learnloop.system.course.domain.task.MobileTaskSubmissionResultVO;
import cn.learnloop.system.course.domain.task.MobileTaskViewVO;
import cn.learnloop.system.course.service.task.IMobileCourseTaskService;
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
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mobile H5 学生端课程任务列表、详情、查看上报、完成/撤销与进度事件接口
 * （/api/mobile/courses/{courseId}/tasks，Issue #78）。
 * <p>所有接口不接受 studentId 参数，仅以当前登录学生的会话与真实成员关系作用域；教师/管理员调用按角色拒绝。</p>
 */
@RestController
@Validated
@RequestMapping("/api/mobile/courses/{courseId}/tasks")
@RequiredArgsConstructor
public class MobileCourseTaskController {

    private final IMobileCourseTaskService mobileCourseTaskService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:task:list')")
    public CommonResult<MobileTaskListVO> listCourseTasks(@PathVariable("courseId") Long courseId,
                                                          @RequestParam(value = "scope", required = false) String scope,
                                                          @RequestParam(value = "completion", required = false) String completion,
                                                          @RequestParam(value = "due", required = false) String due,
                                                          HttpServletRequest request,
                                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileCourseTaskService.listCourseTasks(
                actor,
                courseId,
                scope,
                completion,
                due,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{taskId}")
    @PreAuthorize("@ss.hasPermission('course:task:query')")
    public CommonResult<MobileTaskDetailVO> getTaskDetail(@PathVariable("courseId") Long courseId,
                                                          @PathVariable("taskId") Long taskId,
                                                          HttpServletRequest request,
                                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileCourseTaskService.getTaskDetail(
                actor,
                courseId,
                taskId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{taskId}/views")
    @PreAuthorize("@ss.hasPermission('course:task:view')")
    public CommonResult<MobileTaskViewVO> reportView(@PathVariable("courseId") Long courseId,
                                                     @PathVariable("taskId") Long taskId,
                                                     HttpServletRequest request,
                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileCourseTaskService.reportView(
                actor,
                courseId,
                taskId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PutMapping("/{taskId}/completion")
    @PreAuthorize("@ss.hasPermission('course:task:complete')")
    public CommonResult<MobileTaskProgressVO> updateCompletion(@PathVariable("courseId") Long courseId,
                                                               @PathVariable("taskId") Long taskId,
                                                               @Valid @RequestBody MobileTaskCompletionBO bo,
                                                               HttpServletRequest request,
                                                               HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileCourseTaskService.updateCompletion(
                actor,
                courseId,
                taskId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{taskId}/submissions")
    @PreAuthorize("@ss.hasPermission('course:task:submit')")
    public CommonResult<MobileTaskSubmissionResultVO> submitTask(@PathVariable("courseId") Long courseId,
                                                                 @PathVariable("taskId") Long taskId,
                                                                 @Valid @RequestBody MobileTaskSubmissionBO bo,
                                                                 HttpServletRequest request,
                                                                 HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileCourseTaskService.submitTask(
                actor,
                courseId,
                taskId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{taskId}/progress-events")
    @PreAuthorize("@ss.hasPermission('course:task:history')")
    public CommonResult<MobileTaskProgressEventListVO> listProgressEvents(@PathVariable("courseId") Long courseId,
                                                                          @PathVariable("taskId") Long taskId,
                                                                          HttpServletRequest request,
                                                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileCourseTaskService.listProgressEvents(
                actor,
                courseId,
                taskId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
