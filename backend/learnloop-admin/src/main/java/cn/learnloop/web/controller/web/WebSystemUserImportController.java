package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.system.domain.vo.UserImportResultVO;
import cn.learnloop.system.system.service.user.ISystemUserImportService;
import cn.learnloop.system.system.service.user.ManagementScopeGuard;
import cn.learnloop.system.system.service.user.UserImportWorkbook;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import java.io.IOException;

@RestController
@RequestMapping("/api/web/system/users")
@RequiredArgsConstructor
public class WebSystemUserImportController {

    private final ManagementScopeGuard scopeGuard;
    private final ISystemUserImportService imports;

    @PostMapping("/import")
    @PreAuthorize("@ss.hasPermission('system:user:import')")
    public CommonResult<UserImportResultVO> importUsers(HttpServletRequest request, HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        MultipartFile file = null;
        if (request instanceof MultipartHttpServletRequest parts && parts.getMultiFileMap().size() == 1
                && parts.getFiles("file").size() == 1) {
            file = parts.getFile("file");
        }
        return CommonResult.success(imports.importUsers(SecurityFrameworkUtils.getLoginUser().orElse(null),
                file, AuthControllerSupport.extractMeta(request), request.getRequestURI()));
    }

    @GetMapping("/import-template")
    @PreAuthorize("@ss.hasPermission('system:user:import')")
    public void template(HttpServletRequest request, HttpServletResponse response) throws IOException {
        AuthControllerSupport.setNoStoreHeaders(response);
        scopeGuard.requireAnyScope(SecurityFrameworkUtils.getLoginUser().orElse(null),
                AuthControllerSupport.extractMeta(request), request.getRequestURI());
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=learnloop-user-import-template.xlsx");
        UserImportWorkbook.writeTemplate(response.getOutputStream());
    }
}
