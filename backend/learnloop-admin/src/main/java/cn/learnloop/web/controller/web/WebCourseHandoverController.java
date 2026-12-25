package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.team.bo.HandoverLookupBO;
import cn.learnloop.system.course.domain.team.bo.HandoverPageQueryBO;
import cn.learnloop.system.course.domain.team.bo.HandoverTransferBO;
import cn.learnloop.system.course.domain.team.vo.CourseHandoverResultVO;
import cn.learnloop.system.course.domain.team.vo.HandoverTargetLookupVO;
import cn.learnloop.system.course.domain.team.vo.PendingHandoverCourseVO;
import cn.learnloop.system.course.service.team.ICourseHandoverService;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 独立管理员课程负责人异常交接接口（/api/web/system/course-handovers）。
 * <p>严格限定独立管理员使用；兼管教师与普通教师在服务层显式拒绝并记录 MANAGEMENT_SCOPE_DENIED。</p>
 */
@RestController
@Validated
@RequestMapping("/api/web/system/course-handovers")
@RequiredArgsConstructor
public class WebCourseHandoverController {

    private final ICourseHandoverService handoverService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('system:course-handover:list')")
    public CommonResult<PageResult<PendingHandoverCourseVO>> pagePendingHandovers(@Valid HandoverPageQueryBO query,
                                                                                  HttpServletRequest request,
                                                                                  HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(handoverService.pagePendingHandovers(
                actor,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{courseId}/lookup")
    @PreAuthorize("@ss.hasPermission('system:course-handover:transfer')")
    public CommonResult<HandoverTargetLookupVO> lookupTarget(@PathVariable("courseId") Long courseId,
                                                             @Valid @RequestBody HandoverLookupBO bo,
                                                             HttpServletRequest request,
                                                             HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(handoverService.lookupHandoverTarget(
                actor,
                courseId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{courseId}/transfer")
    @PreAuthorize("@ss.hasPermission('system:course-handover:transfer')")
    public CommonResult<CourseHandoverResultVO> executeHandover(@PathVariable("courseId") Long courseId,
                                                                @Valid @RequestBody HandoverTransferBO bo,
                                                                HttpServletRequest request,
                                                                HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(handoverService.executeHandover(
                actor,
                courseId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
