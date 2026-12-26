package cn.learnloop.web.controller.web;

import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointImportPreviewVO;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointImportResultVO;
import cn.learnloop.system.course.service.knowledge.IKnowledgePointImportService;
import cn.learnloop.system.course.service.knowledge.KnowledgePointImportWorkbook;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.Part;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.multipart.MultipartHttpServletRequest;

import java.io.IOException;
import java.util.Collection;

/**
 * Web 端课程知识点 Excel 模板下载、绑定预览与原子确认导入接口（Issue #76）。
 */
@Slf4j
@RestController
@RequestMapping("/api/web/courses/{courseId}/knowledge-points")
@RequiredArgsConstructor
public class WebKnowledgePointImportController {

    private final IKnowledgePointImportService importService;

    @GetMapping("/import-template")
    @PreAuthorize("@ss.hasPermission('course:knowledge:import')")
    public void downloadTemplate(@PathVariable("courseId") Long courseId,
                                 HttpServletRequest request,
                                 HttpServletResponse response) throws IOException {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        importService.assertCanDownloadTemplate(
                actor,
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        response.setContentType("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        response.setHeader("Content-Disposition", "attachment; filename=learnloop-knowledge-point-import-template.xlsx");
        KnowledgePointImportWorkbook.writeTemplate(response.getOutputStream());
    }

    @PostMapping("/import-preview")
    @PreAuthorize("@ss.hasPermission('course:knowledge:import')")
    public CommonResult<KnowledgePointImportPreviewVO> previewImport(@PathVariable("courseId") Long courseId,
                                                                     HttpServletRequest request,
                                                                     HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        try {
            MultipartFile file = extractSingleFile(request);
            LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
            return CommonResult.success(importService.previewImport(
                    actor,
                    courseId,
                    file,
                    AuthControllerSupport.extractMeta(request),
                    request.getRequestURI()
            ));
        } finally {
            cleanupMultipartTempFiles(request);
        }
    }

    @PostMapping("/import")
    @PreAuthorize("@ss.hasPermission('course:knowledge:import')")
    public CommonResult<KnowledgePointImportResultVO> confirmImport(@PathVariable("courseId") Long courseId,
                                                                    HttpServletRequest request,
                                                                    HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        try {
            MultipartFile file = extractSingleFile(request);
            String previewVersion = request.getParameter("previewVersion");
            LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
            return CommonResult.success(importService.confirmImport(
                    actor,
                    courseId,
                    file,
                    previewVersion,
                    AuthControllerSupport.extractMeta(request),
                    request.getRequestURI()
            ));
        } finally {
            cleanupMultipartTempFiles(request);
        }
    }

    private static MultipartFile extractSingleFile(HttpServletRequest request) {
        if (request instanceof MultipartHttpServletRequest parts
                && parts.getMultiFileMap().size() == 1
                && parts.getFiles("file").size() == 1) {
            return parts.getFile("file");
        }
        return null;
    }

    private static void cleanupMultipartTempFiles(HttpServletRequest request) {
        if (!(request instanceof MultipartHttpServletRequest)) {
            return;
        }
        try {
            Collection<Part> parts = request.getParts();
            if (parts == null) {
                return;
            }
            for (Part part : parts) {
                if (part != null && part.getSubmittedFileName() != null) {
                    try {
                        part.delete();
                    } catch (IOException ex) {
                        log.warn("[knowledge-import][failed to delete multipart temp file err={}]",
                                ex.getClass().getSimpleName());
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("[knowledge-import][multipart cleanup skipped err={}]", ex.getClass().getSimpleName());
        }
    }
}
