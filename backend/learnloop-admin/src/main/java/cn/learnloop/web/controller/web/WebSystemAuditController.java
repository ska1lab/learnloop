package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.system.domain.bo.AuditLogPageQueryBO;
import cn.learnloop.system.system.domain.vo.AuditLogDetailVO;
import cn.learnloop.system.system.domain.vo.AuditLogSummaryVO;
import cn.learnloop.system.system.service.audit.ISystemAuditService;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Web 端安全审计只读查询接口（/api/web/system/audit-logs）。
 * <p>严格只读：不提供编辑、任意删除或导出接口；列表与详情分别校验权限与管理范围三维隔离。</p>
 */
@RestController
@RequestMapping("/api/web/system/audit-logs")
@RequiredArgsConstructor
public class WebSystemAuditController {

    private final ISystemAuditService systemAuditService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('system:audit:list')")
    public CommonResult<PageResult<AuditLogSummaryVO>> pageAuditLogs(@Valid AuditLogPageQueryBO query,
                                                                     HttpServletRequest request,
                                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(systemAuditService.pageAuditLogs(
                actor,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('system:audit:query')")
    public CommonResult<AuditLogDetailVO> getAuditLogDetail(@PathVariable("id") Long id,
                                                            HttpServletRequest request,
                                                            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(systemAuditService.getAuditLogDetail(
                actor,
                id,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }
}
