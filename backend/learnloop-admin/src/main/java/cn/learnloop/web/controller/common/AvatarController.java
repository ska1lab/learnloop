package cn.learnloop.web.controller.common;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.infra.domain.vo.AvatarVO;
import cn.learnloop.system.infra.service.IAvatarService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartHttpServletRequest;

@RestController
@RequiredArgsConstructor
public class AvatarController {
    private final IAvatarService avatars;

    @PostMapping({"/api/web/profile/avatar", "/api/mobile/profile/avatar"})
    public CommonResult<AvatarVO> uploadMine(HttpServletRequest request, HttpServletResponse response) {
        return upload(null, request, response);
    }

    @GetMapping({"/api/web/profile/avatar", "/api/mobile/profile/avatar"})
    public ResponseEntity<byte[]> readMine(HttpServletRequest request, HttpServletResponse response) {
        return read(null, request, response);
    }

    @PreAuthorize("@ss.hasPermission('system:user:update')")
    @PostMapping("/api/web/system/users/{id}/avatar")
    public CommonResult<AvatarVO> uploadManaged(@PathVariable("id") Long id,
                                                           HttpServletRequest request, HttpServletResponse response) {
        return upload(id, request, response);
    }

    @PreAuthorize("@ss.hasPermission('system:user:query')")
    @GetMapping("/api/web/system/users/{id}/avatar")
    public ResponseEntity<byte[]> readManaged(@PathVariable("id") Long id,
                                              HttpServletRequest request, HttpServletResponse response) {
        return read(id, request, response);
    }

    private CommonResult<AvatarVO> upload(Long id, HttpServletRequest request, HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        if (!(request instanceof MultipartHttpServletRequest parts) || !request.getParameterMap().isEmpty()
                || parts.getMultiFileMap().size() != 1 || parts.getFiles("file").size() != 1) {
            throw new ServiceException(GlobalErrorCodeConstants.BAD_REQUEST, "请提交单个头像文件");
        }
        return CommonResult.success(new AvatarVO(avatars.upload(target(id, request), parts.getFile("file"))));
    }

    private ResponseEntity<byte[]> read(Long id, HttpServletRequest request, HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        byte[] png = avatars.read(target(id, request), request.getParameter("v"));
        return png == null ? ResponseEntity.notFound().build()
                : ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).header("X-Content-Type-Options", "nosniff").body(png);
    }

    private IAvatarService.Target target(Long id, HttpServletRequest request) {
        return new IAvatarService.Target(SecurityFrameworkUtils.getLoginUser().orElseThrow(), id,
                AuthControllerSupport.extractMeta(request), request.getRequestURI());
    }
}
