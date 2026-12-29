package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationCorrectBO;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationPublishBO;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationVO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionDetailVO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionPageVO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionQueryBO;
import cn.learnloop.system.course.service.task.ICourseTaskEvaluationService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * M4 MVP-02 教师 Web 逐份批改与人工评价接口。
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/tasks/{taskId}/submissions")
@RequiredArgsConstructor
public class WebCourseTaskEvaluationController {

    private final ICourseTaskEvaluationService evaluationService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:task:grade')")
    public CommonResult<CourseTaskSubmissionPageVO> listSubmissions(@PathVariable("courseId") Long courseId,
                                                                    @PathVariable("taskId") Long taskId,
                                                                    @Valid CourseTaskSubmissionQueryBO query,
                                                                    HttpServletRequest request,
                                                                    HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(evaluationService.listSubmissions(
                actor, courseId, taskId, query,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @GetMapping("/{submissionId}")
    @PreAuthorize("@ss.hasPermission('course:task:grade')")
    public CommonResult<CourseTaskSubmissionDetailVO> getSubmissionDetail(@PathVariable("courseId") Long courseId,
                                                                          @PathVariable("taskId") Long taskId,
                                                                          @PathVariable("submissionId") Long submissionId,
                                                                          HttpServletRequest request,
                                                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(evaluationService.getSubmissionDetail(
                actor, courseId, taskId, submissionId,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PostMapping("/{submissionId}/evaluations")
    @PreAuthorize("@ss.hasPermission('course:task:grade')")
    public CommonResult<CourseTaskEvaluationVO> publishEvaluation(@PathVariable("courseId") Long courseId,
                                                                  @PathVariable("taskId") Long taskId,
                                                                  @PathVariable("submissionId") Long submissionId,
                                                                  @Valid @RequestBody CourseTaskEvaluationPublishBO bo,
                                                                  HttpServletRequest request,
                                                                  HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(evaluationService.publishEvaluation(
                actor, courseId, taskId, submissionId, bo,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PatchMapping("/{submissionId}/evaluations/{evaluationId}")
    @PreAuthorize("@ss.hasPermission('course:task:grade')")
    public CommonResult<CourseTaskEvaluationVO> correctEvaluation(@PathVariable("courseId") Long courseId,
                                                                  @PathVariable("taskId") Long taskId,
                                                                  @PathVariable("submissionId") Long submissionId,
                                                                  @PathVariable("evaluationId") Long evaluationId,
                                                                  @Valid @RequestBody CourseTaskEvaluationCorrectBO bo,
                                                                  HttpServletRequest request,
                                                                  HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(evaluationService.correctEvaluation(
                actor, courseId, taskId, submissionId, evaluationId, bo,
                AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }
}
