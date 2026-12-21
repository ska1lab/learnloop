package cn.learnloop.module.infra.controller;

import cn.learnloop.framework.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.common.pojo.CommonResult;
import cn.learnloop.framework.security.core.LoginUser;
import cn.learnloop.framework.security.core.SecurityFrameworkUtils;
import cn.learnloop.module.infra.dal.dataobject.InfraFileDO;
import cn.learnloop.module.infra.service.audit.AuditLogService;
import cn.learnloop.module.infra.service.file.InfraFileService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Data;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;

@Tag(name = "文件存储管理")
@RestController
@RequestMapping("/api/infra/files")
public class InfraFileController {

    private final InfraFileService fileService;
    private final AuditLogService auditLogService;

    public InfraFileController(InfraFileService fileService, AuditLogService auditLogService) {
        this.fileService = fileService;
        this.auditLogService = auditLogService;
    }

    @Operation(summary = "上传文件")
    @PostMapping(value = "/upload", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("@ss.hasPermission('infra:file:upload')")
    public CommonResult<FileRespVO> upload(@RequestParam("file") MultipartFile file,
                                           @RequestParam(value = "courseId", required = false) Long courseId,
                                           HttpServletRequest request) throws IOException {
        LoginUser user = SecurityFrameworkUtils.getLoginUser().orElse(null);
        if (user == null) {
            return CommonResult.error(GlobalErrorCodeConstants.UNAUTHORIZED);
        }
        InfraFileDO saved = fileService.upload(
                user.getUserId(), courseId, file.getOriginalFilename(), file.getContentType(), file.getBytes());
        auditLogService.record(user.getUserId(), "", "FILE_UPLOAD", "/api/infra/files/upload",
                courseId, "SUCCESS", "fileId=" + saved.getId() + " size=" + saved.getSizeBytes(),
                request.getRemoteAddr(), request.getHeader("User-Agent"));
        return CommonResult.success(toResp(saved));
    }

    @Operation(summary = "查询文件元数据")
    @GetMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('infra:file:download')")
    public CommonResult<FileRespVO> get(@PathVariable("id") Long id) {
        return CommonResult.success(toResp(fileService.getFileMeta(id)));
    }

    @Operation(summary = "下载文件")
    @GetMapping("/{id}/download")
    @PreAuthorize("@ss.hasPermission('infra:file:download')")
    public ResponseEntity<byte[]> download(@PathVariable("id") Long id) {
        InfraFileDO meta = fileService.getFileMeta(id);
        byte[] content = fileService.download(id);
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(meta.getContentType()));
        headers.setContentDisposition(ContentDisposition.attachment()
                .filename(meta.getOriginalName(), StandardCharsets.UTF_8)
                .build());
        return ResponseEntity.ok().headers(headers).body(content);
    }

    @Operation(summary = "删除文件")
    @DeleteMapping("/{id}")
    @PreAuthorize("@ss.hasPermission('infra:file:delete')")
    public CommonResult<Void> delete(@PathVariable("id") Long id, HttpServletRequest request) {
        LoginUser user = SecurityFrameworkUtils.getLoginUser().orElse(null);
        fileService.delete(id);
        auditLogService.record(user == null ? null : user.getUserId(), "", "FILE_DELETE",
                "/api/infra/files/" + id, null, "SUCCESS", "deleted fileId=" + id,
                request.getRemoteAddr(), request.getHeader("User-Agent"));
        return CommonResult.success();
    }

    private static FileRespVO toResp(InfraFileDO f) {
        FileRespVO vo = new FileRespVO();
        vo.setId(f.getId());
        vo.setCourseId(f.getCourseId());
        vo.setUploaderId(f.getUploaderId());
        vo.setOriginalName(f.getOriginalName());
        vo.setContentType(f.getContentType());
        vo.setSizeBytes(f.getSizeBytes());
        vo.setSha256(f.getSha256());
        vo.setCreateTime(f.getCreateTime());
        return vo;
    }

    @Data
    public static class FileRespVO {
        private Long id;
        private Long courseId;
        private Long uploaderId;
        private String originalName;
        private String contentType;
        private Long sizeBytes;
        private String sha256;
        private LocalDateTime createTime;
    }
}
