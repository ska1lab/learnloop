package cn.learnloop.web.controller.mobile;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.task.MobileRecentFeedbackListVO;
import cn.learnloop.system.course.service.task.IMobileFeedbackService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Mobile H5 学生首页近期反馈接口（/api/mobile/feedback/recent，M5.5 5C）。
 * <p>不接受任何请求参数或 studentId，仅以当前登录学生会话作用域查询本人已发布评价。</p>
 */
@RestController
@RequestMapping("/api/mobile/feedback")
@RequiredArgsConstructor
public class MobileFeedbackController {

    private final IMobileFeedbackService mobileFeedbackService;

    @GetMapping("/recent")
    @PreAuthorize("@ss.hasPermission('course:task:query')")
    public CommonResult<MobileRecentFeedbackListVO> getRecentFeedback(HttpServletRequest request,
                                                                      HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(mobileFeedbackService.getRecentFeedback(
                actor,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
