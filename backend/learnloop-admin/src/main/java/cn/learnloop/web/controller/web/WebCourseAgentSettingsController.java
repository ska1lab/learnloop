package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.agent.domain.bo.CourseAgentSettingBO;
import cn.learnloop.system.agent.domain.vo.CourseAgentSettingVO;
import cn.learnloop.system.agent.service.ICourseAgentSettingService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 教师端课程 AI 总开关（M4 MVP-05）。
 */
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/agent/settings")
@RequiredArgsConstructor
public class WebCourseAgentSettingsController {

    private final ICourseAgentSettingService settingService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:agent:setting:manage')")
    public CommonResult<CourseAgentSettingVO> get(@PathVariable("courseId") Long courseId,
                                                  HttpServletRequest request,
                                                  HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(settingService.get(
                actor, courseId, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @PutMapping
    @PreAuthorize("@ss.hasPermission('course:agent:setting:manage')")
    public CommonResult<CourseAgentSettingVO> update(@PathVariable("courseId") Long courseId,
                                                     @Valid @RequestBody CourseAgentSettingBO body,
                                                     HttpServletRequest request,
                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(settingService.update(
                actor, courseId, body, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }
}
