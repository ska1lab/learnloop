package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.system.domain.bo.SessionPageQueryBO;
import cn.learnloop.system.system.domain.vo.SystemSessionVO;
import cn.learnloop.system.system.service.session.ISystemSessionService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 端在线会话管理接口（/api/web/system/sessions，查询与强制下线分别校验权限）。
 */
@RestController
@RequestMapping("/api/web/system/sessions")
@RequiredArgsConstructor
public class WebSystemSessionController {

    private final ISystemSessionService systemSessionService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('system:session:list')")
    public CommonResult<PageResult<SystemSessionVO>> pageSessions(@Valid SessionPageQueryBO query,
                                                                  HttpServletRequest request,
                                                                  HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(systemSessionService.pageSessions(
                actor,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('system:session:revoke')")
    public CommonResult<Void> revokeSession(@PathVariable("id") Long id,
                                            HttpServletRequest request,
                                            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        systemSessionService.revokeSessionByAdmin(
                actor,
                id,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        return CommonResult.success(null);
    }
}
