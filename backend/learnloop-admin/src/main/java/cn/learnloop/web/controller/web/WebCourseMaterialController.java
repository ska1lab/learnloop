package cn.learnloop.web.controller.web;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.MaterialErrorCodeConstants;
import cn.learnloop.common.pojo.CommonResult;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.security.LoginUser;
import cn.learnloop.framework.security.SecurityFrameworkUtils;
import cn.learnloop.system.ai.material.domain.bo.MaterialPageQueryBO;
import cn.learnloop.system.ai.material.domain.bo.MaterialUpdateBO;
import cn.learnloop.system.ai.material.domain.vo.MaterialDetailVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialListItemVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialQuotaVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialUploadResultVO;
import cn.learnloop.system.ai.material.service.ICourseMaterialService;
import cn.learnloop.system.ai.material.service.MaterialDownload;
import cn.learnloop.system.ai.material.service.MaterialRules;
import cn.learnloop.web.controller.common.AuthControllerSupport;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpHeaders;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.List;

/**
 * Web 教师端课程资料管理、私有原件与授权查阅接口（/api/web/courses/{courseId}/materials，M3-E03）。
 */
@Slf4j
@RestController
@Validated
@RequestMapping("/api/web/courses/{courseId}/materials")
@RequiredArgsConstructor
public class WebCourseMaterialController {

    private static final int COPY_BUFFER_SIZE = 8192;
    private static final String CACHE_CONTROL_PRIVATE_NO_STORE = "no-store, private";
    private static final byte[] RANGE_NOT_SATISFIABLE_BODY = (
            "{\"code\":" + MaterialErrorCodeConstants.MATERIAL_RANGE_NOT_SATISFIABLE.code()
                    + ",\"msg\":\"" + MaterialErrorCodeConstants.MATERIAL_RANGE_NOT_SATISFIABLE.msg()
                    + "\",\"data\":null}").getBytes(StandardCharsets.UTF_8);

    private final ICourseMaterialService courseMaterialService;

    @GetMapping
    @PreAuthorize("@ss.hasPermission('course:material:list')")
    public CommonResult<PageResult<MaterialListItemVO>> pageMaterials(@PathVariable("courseId") Long courseId,
                                                                      @Valid MaterialPageQueryBO query,
                                                                      HttpServletRequest request,
                                                                      HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseMaterialService.pageMaterials(
                actor,
                courseId,
                query,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/quota")
    @PreAuthorize("@ss.hasPermission('course:material:list')")
    public CommonResult<MaterialQuotaVO> getQuota(@PathVariable("courseId") Long courseId,
                                                  HttpServletRequest request,
                                                  HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseMaterialService.getQuota(
                actor,
                courseId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{materialId}")
    @PreAuthorize("@ss.hasPermission('course:material:query')")
    public CommonResult<MaterialDetailVO> getMaterialDetail(@PathVariable("courseId") Long courseId,
                                                            @PathVariable("materialId") Long materialId,
                                                            HttpServletRequest request,
                                                            HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseMaterialService.getMaterialDetail(
                actor,
                courseId,
                materialId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping
    @PreAuthorize("@ss.hasPermission('course:material:upload')")
    public CommonResult<MaterialUploadResultVO> uploadMaterial(@PathVariable("courseId") Long courseId,
                                                               @RequestParam(name = "name", required = false) String name,
                                                               @RequestParam(name = "description", required = false) String description,
                                                               @RequestParam(name = "category", required = false) String category,
                                                               @RequestParam(name = "knowledgePointIds", required = false) List<Long> knowledgePointIds,
                                                               @RequestParam(name = "file", required = false) MultipartFile file,
                                                               @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                               HttpServletRequest request,
                                                               HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseMaterialService.uploadMaterial(
                actor,
                courseId,
                name,
                description,
                category,
                knowledgePointIds,
                file,
                idempotencyKey,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PatchMapping("/{materialId}")
    @PreAuthorize("@ss.hasPermission('course:material:update')")
    public CommonResult<MaterialDetailVO> updateMaterial(@PathVariable("courseId") Long courseId,
                                                         @PathVariable("materialId") Long materialId,
                                                         @Valid @RequestBody MaterialUpdateBO bo,
                                                         HttpServletRequest request,
                                                         HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseMaterialService.updateMaterial(
                actor,
                courseId,
                materialId,
                bo,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{materialId}/replace")
    @PreAuthorize("@ss.hasPermission('course:material:replace')")
    public CommonResult<MaterialUploadResultVO> replaceMaterial(@PathVariable("courseId") Long courseId,
                                                                @PathVariable("materialId") Long materialId,
                                                                @RequestParam(name = "expectedVersion", required = false) Integer expectedVersion,
                                                                @RequestParam(name = "file", required = false) MultipartFile file,
                                                                @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
                                                                HttpServletRequest request,
                                                                HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseMaterialService.replaceMaterial(
                actor,
                courseId,
                materialId,
                expectedVersion,
                file,
                idempotencyKey,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{materialId}/versions/{versionId}/confirm-hidden-content")
    @PreAuthorize("@ss.hasPermission('course:material:update')")
    public CommonResult<MaterialDetailVO> confirmHiddenContent(@PathVariable("courseId") Long courseId,
                                                               @PathVariable("materialId") Long materialId,
                                                               @PathVariable("versionId") Long versionId,
                                                               HttpServletRequest request,
                                                               HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseMaterialService.confirmHiddenContent(
                actor,
                courseId,
                materialId,
                versionId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @DeleteMapping("/{materialId}")
    @PreAuthorize("@ss.hasPermission('course:material:delete')")
    public CommonResult<MaterialDetailVO> deleteMaterial(@PathVariable("courseId") Long courseId,
                                                         @PathVariable("materialId") Long materialId,
                                                         @RequestParam(name = "expectedVersion", required = false) Integer expectedVersion,
                                                         HttpServletRequest request,
                                                         HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseMaterialService.deleteMaterial(
                actor,
                courseId,
                materialId,
                expectedVersion,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @PostMapping("/{materialId}/restore")
    @PreAuthorize("@ss.hasPermission('course:material:restore')")
    public CommonResult<MaterialDetailVO> restoreMaterial(@PathVariable("courseId") Long courseId,
                                                          @PathVariable("materialId") Long materialId,
                                                          HttpServletRequest request,
                                                          HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        return CommonResult.success(courseMaterialService.restoreMaterial(
                actor,
                courseId,
                materialId,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        ));
    }

    @GetMapping("/{materialId}/versions/{versionId}/original")
    @PreAuthorize("@ss.hasPermission('course:material:download')")
    public void downloadOriginal(@PathVariable("courseId") Long courseId,
                                 @PathVariable("materialId") Long materialId,
                                 @PathVariable("versionId") Long versionId,
                                 @RequestHeader(value = "Range", required = false) String rangeHeader,
                                 HttpServletRequest request,
                                 HttpServletResponse response) {
        AuthControllerSupport.setNoStoreHeaders(response);
        LoginUser actor = SecurityFrameworkUtils.getLoginUser().orElse(null);
        MaterialDownload download = courseMaterialService.downloadVersionOriginal(
                actor,
                courseId,
                materialId,
                versionId,
                rangeHeader,
                AuthControllerSupport.extractMeta(request),
                request.getRequestURI()
        );
        writeDownload(download, response);
    }

    private void writeDownload(MaterialDownload download, HttpServletResponse response) {
        if (download.rangeNotSatisfiable()) {
            writeRangeNotSatisfiable(download, response);
            return;
        }
        try (InputStream input = Files.newInputStream(download.objectPath(), LinkOption.NOFOLLOW_LINKS)) {
            input.skipNBytes(download.start());
            response.setStatus(download.status());
            response.setContentType(download.format().contentType());
            response.setHeader(HttpHeaders.CONTENT_DISPOSITION,
                    MaterialRules.contentDisposition(download.originalFileName()));
            response.setHeader(HttpHeaders.ACCEPT_RANGES, "bytes");
            response.setHeader("X-Content-Type-Options", "nosniff");
            response.setHeader(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL_PRIVATE_NO_STORE);
            if (download.status() == MaterialRules.HTTP_PARTIAL_CONTENT) {
                response.setHeader(HttpHeaders.CONTENT_RANGE,
                        "bytes " + download.start() + "-" + download.end() + "/" + download.totalSize());
            }
            response.setContentLengthLong(download.contentLength());
            OutputStream output = response.getOutputStream();
            copyExactly(input, output, download.contentLength());
            output.flush();
        } catch (IOException ex) {
            if (!response.isCommitted()) {
                throw new ServiceException(MaterialErrorCodeConstants.MATERIAL_ORIGINAL_MISSING);
            }
            log.warn("material original download stream interrupted: error={}", ex.getClass().getSimpleName());
        }
    }

    private void writeRangeNotSatisfiable(MaterialDownload download, HttpServletResponse response) {
        response.setStatus(MaterialRules.HTTP_RANGE_NOT_SATISFIABLE);
        response.setContentType("application/json;charset=UTF-8");
        response.setHeader(HttpHeaders.CONTENT_RANGE, "bytes */" + download.totalSize());
        response.setHeader(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL_PRIVATE_NO_STORE);
        response.setHeader("X-Content-Type-Options", "nosniff");
        response.setContentLength(RANGE_NOT_SATISFIABLE_BODY.length);
        try {
            OutputStream output = response.getOutputStream();
            output.write(RANGE_NOT_SATISFIABLE_BODY);
            output.flush();
        } catch (IOException ex) {
            log.warn("material range error response interrupted: error={}", ex.getClass().getSimpleName());
        }
    }

    private static void copyExactly(InputStream input, OutputStream output, long length) throws IOException {
        byte[] buffer = new byte[COPY_BUFFER_SIZE];
        long remaining = length;
        while (remaining > 0) {
            int read = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
            if (read < 0) {
                throw new EOFException("material original ended before declared length");
            }
            output.write(buffer, 0, read);
            remaining -= read;
        }
    }
}
