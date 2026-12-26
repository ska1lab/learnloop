package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.task.MobileTaskTodoVO;
import cn.learnloop.system.course.service.task.IMobileCourseTaskService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mobile H5 学生学习首页待办聚合接口（/api/mobile/tasks/todo，Issue #78）。
 */
@RestController
@RequestMapping("/api/mobile/tasks")
@RequiredArgsConstructor
public class MobileTaskTodoController {

    private final IMobileCourseTaskService mobileCourseTaskService;

    @GetMapping("/todo")
    @PreAuthorize("@ss.hasPermission('course:task:todo')")
    public CommonResult<MobileTaskTodoVO> getTodo(HttpServletRequest request, HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileCourseTaskService.getTodo(
                actor,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
