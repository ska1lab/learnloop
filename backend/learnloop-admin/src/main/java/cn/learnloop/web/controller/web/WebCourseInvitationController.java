package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.invitation.CourseInvitationIssuedVO;
import cn.learnloop.system.course.domain.invitation.CourseInvitationVO;
import cn.learnloop.system.course.domain.invitation.OpenCourseInvitationBO;
import cn.learnloop.system.course.domain.invitation.ResetCourseInvitationBO;
import cn.learnloop.system.course.service.invitation.ICourseInvitationService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 教师端课程邀请码管理接口（/api/web/courses/{courseId}/invitation，Issue #74）。
 * <p>全部响应均设置 {@code Cache-Control: no-store}；仅开启/重置成功响应返回一次明文 {@code code}。</p>
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/invitation")
@RequiredArgsConstructor
public class WebCourseInvitationController {

    private final ICourseInvitationService invitationService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:invitation:query')")
    public CommonResult<CourseInvitationVO> getInvitation(@PathVariable("courseId") Long courseId,
                                                          HttpServletRequest request,
                                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(invitationService.getInvitation(
                actor,
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/open")
    @PreAuthorize("@ss.hasPermission('course:invitation:open')")
    public CommonResult<CourseInvitationIssuedVO> openInvitation(@PathVariable("courseId") Long courseId,
                                                                 @RequestBody(required = false) @Valid OpenCourseInvitationBO bo,
                                                                 HttpServletRequest request,
                                                                 HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(invitationService.openInvitation(
                actor,
                courseId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/reset")
    @PreAuthorize("@ss.hasPermission('course:invitation:reset')")
    public CommonResult<CourseInvitationIssuedVO> resetInvitation(@PathVariable("courseId") Long courseId,
                                                                  @RequestBody @Valid ResetCourseInvitationBO bo,
                                                                  HttpServletRequest request,
                                                                  HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(invitationService.resetInvitation(
                actor,
                courseId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @DeleteMapping
    @PreAuthorize("@ss.hasPermission('course:invitation:close')")
    public CommonResult<CourseInvitationVO> closeInvitation(@PathVariable("courseId") Long courseId,
                                                            @RequestParam("version") Integer version,
                                                            HttpServletRequest request,
                                                            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(invitationService.closeInvitation(
                actor,
                courseId,
                version,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
