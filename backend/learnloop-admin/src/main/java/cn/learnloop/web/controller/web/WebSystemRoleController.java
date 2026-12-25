package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.system.domain.vo.RoleVO;
import cn.learnloop.system.system.service.user.ISystemUserService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Web 端可分配角色查询接口（/api/web/system/roles，仅独立管理员可访问）。
 */
@RestController
@RequestMapping("/api/web/system/roles")
@RequiredArgsConstructor
public class WebSystemRoleController {

    private final ISystemUserService systemUserService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('system:user:assign-role')")
    public CommonResult<List<RoleVO>> listAssignableRoles(HttpServletRequest request,
                                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(systemUserService.listAssignableRoles(
                actor,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
