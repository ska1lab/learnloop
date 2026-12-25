package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.team.bo.TransferOwnerBO;
import cn.learnloop.system.course.domain.team.vo.CourseTransferResultVO;
import cn.learnloop.system.course.service.team.ICourseTeacherTeamService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 端课程教师团队专属接口（#72）：协作教师退出与负责人正常转让。
 * <p>师生共用的 5 个成员端点（members / member-events / lookup / add / remove）由主控集成阶段统一通过 WebCourseMemberController 接线。</p>
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}")
@RequiredArgsConstructor
public class WebCourseTeacherController {

    private final ICourseTeacherTeamService teacherTeamService;

    @PostMapping("/leave")
    @PreAuthorize("@ss.hasPermission('course:member:leave')")
    public CommonResult<Void> leaveCourse(@PathVariable("courseId") Long courseId,
                                          HttpServletRequest request,
                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        teacherTeamService.leaveCourse(
                actor,
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success(null);
    }

    @PostMapping("/transfer")
    @PreAuthorize("@ss.hasPermission('course:course:transfer')")
    public CommonResult<CourseTransferResultVO> transferOwner(@PathVariable("courseId") Long courseId,
                                                              @Valid @RequestBody TransferOwnerBO bo,
                                                              HttpServletRequest request,
                                                              HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(teacherTeamService.transferOwner(
                actor,
                courseId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
