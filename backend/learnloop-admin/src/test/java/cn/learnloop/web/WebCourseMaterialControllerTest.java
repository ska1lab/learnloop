package cn.learnloop.web;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.ai.material.domain.bo.MaterialPageQueryBO;
import cn.learnloop.system.ai.material.domain.bo.MaterialUpdateBO;
import cn.learnloop.system.ai.material.domain.enums.MaterialFileFormat;
import cn.learnloop.system.ai.material.domain.vo.MaterialDetailVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialListItemVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialQuotaVO;
import cn.learnloop.system.ai.material.domain.vo.MaterialUploadResultVO;
import cn.learnloop.system.ai.material.service.ICourseMaterialService;
import cn.learnloop.system.ai.material.service.MaterialDownload;
import cn.learnloop.web.controller.web.WebCourseMaterialController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebCourseMaterialControllerTest {

    private ICourseMaterialService service;
    private MockMvc mockMvc;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        service = mock(ICourseMaterialService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebCourseMaterialController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void mapsMaterialMultipartFailuresToMaterialErrorCodes() {
        GlobalExceptionHandler handler = new GlobalExceptionHandler();
        MockHttpServletRequest uploadRequest = new MockHttpServletRequest();
        uploadRequest.setRequestURI("/api/web/courses/10/materials");
        assertEquals(300004, handler.handleInvalidUpload(new MaxUploadSizeExceededException(100), uploadRequest).getCode());
        assertEquals(300003, handler.handleInvalidUpload(new MultipartException("bad multipart"), uploadRequest).getCode());

        MockHttpServletRequest replaceRequest = new MockHttpServletRequest();
        replaceRequest.setRequestURI("/api/web/courses/10/materials/5/replace");
        assertEquals(300004, handler.handleInvalidUpload(new MaxUploadSizeExceededException(100), replaceRequest).getCode());

        MockHttpServletRequest zhCourseImport = new MockHttpServletRequest();
        zhCourseImport.setRequestURI("/api/web/courses/10/members/import");
        assertEquals(200801, handler.handleInvalidUpload(new MaxUploadSizeExceededException(100), zhCourseImport).getCode());

        MockHttpServletRequest unrelated = new MockHttpServletRequest();
        unrelated.setRequestURI("/api/web/profile/avatar");
        assertEquals(400, handler.handleInvalidUpload(new MultipartException("bad"), unrelated).getCode());
    }

    @Test
    void declaresExplicitPreAuthorizeOnEveryEndpoint() throws Exception {
        assertEquals("@ss.hasPermission('course:material:list')", preAuthorize("pageMaterials"));
        assertEquals("@ss.hasPermission('course:material:list')", preAuthorize("getQuota"));
        assertEquals("@ss.hasPermission('course:material:query')", preAuthorize("getMaterialDetail"));
        assertEquals("@ss.hasPermission('course:material:upload')", preAuthorize("uploadMaterial"));
        assertEquals("@ss.hasPermission('course:material:update')", preAuthorize("updateMaterial"));
        assertEquals("@ss.hasPermission('course:material:replace')", preAuthorize("replaceMaterial"));
        assertEquals("@ss.hasPermission('course:material:update')", preAuthorize("confirmHiddenContent"));
        assertEquals("@ss.hasPermission('course:material:delete')", preAuthorize("deleteMaterial"));
        assertEquals("@ss.hasPermission('course:material:restore')", preAuthorize("restoreMaterial"));
        assertEquals("@ss.hasPermission('course:material:download')", preAuthorize("downloadOriginal"));
    }

    @Test
    void pagesListsQuotaDetailAndDelegatesMetadataEndpoints() throws Exception {
        when(service.pageMaterials(any(), eq(10L), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(new MaterialListItemVO(
                        "5", "第一章", null, "COURSEWARE", "TEACHER_ONLY", 1,
                        false, null, null, null)), 1L));

        mockMvc.perform(get("/api/web/courses/10/materials")
                        .param("view", "all")
                        .param("keyword", "第一")
                        .param("category", "COURSEWARE")
                        .param("knowledgePointId", "3")
                        .param("visibility", "TEACHER_ONLY")
                        .param("indexStatus", "PENDING")
                        .param("pageNo", "1")
                        .param("pageSize", "20"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value("5"));

        ArgumentCaptor<MaterialPageQueryBO> queryCaptor = ArgumentCaptor.forClass(MaterialPageQueryBO.class);
        verify(service).pageMaterials(any(), eq(10L), queryCaptor.capture(), any(), eq("/api/web/courses/10/materials"));
        assertEquals("all", queryCaptor.getValue().getView());
        assertEquals("第一", queryCaptor.getValue().getKeyword());
        assertEquals(3L, queryCaptor.getValue().getKnowledgePointId());
        assertEquals(20, queryCaptor.getValue().getPageSize());

        when(service.getQuota(any(), eq(10L), any(), any()))
                .thenReturn(new MaterialQuotaVO(1000L, 200L, 800L, false));
        mockMvc.perform(get("/api/web/courses/10/materials/quota"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.quotaBytes").value(1000))
                .andExpect(jsonPath("$.data.remainingBytes").value(800));

        MaterialDetailVO detail = detail(5L);
        when(service.getMaterialDetail(any(), eq(10L), eq(5L), any(), any())).thenReturn(detail);
        mockMvc.perform(get("/api/web/courses/10/materials/5"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.id").value("5"));

        when(service.updateMaterial(any(), eq(10L), eq(5L), any(), any(), any())).thenReturn(detail);
        mockMvc.perform(patch("/api/web/courses/10/materials/5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":1,\"visibility\":\"ALL_COURSE\",\"knowledgePointIds\":[2,3]}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));
        ArgumentCaptor<MaterialUpdateBO> updateCaptor = ArgumentCaptor.forClass(MaterialUpdateBO.class);
        verify(service).updateMaterial(any(), eq(10L), eq(5L), updateCaptor.capture(), any(),
                eq("/api/web/courses/10/materials/5"));
        assertEquals(1, updateCaptor.getValue().getExpectedVersion());
        assertEquals("ALL_COURSE", updateCaptor.getValue().getVisibility());
        assertTrue(updateCaptor.getValue().isVisibilityPresent());
        assertEquals(List.of(2L, 3L), updateCaptor.getValue().getKnowledgePointIds());
        assertFalse(updateCaptor.getValue().hasUnknownFields());

        when(service.confirmHiddenContent(any(), eq(10L), eq(5L), eq(7L), any(), any())).thenReturn(detail);
        mockMvc.perform(post("/api/web/courses/10/materials/5/versions/7/confirm-hidden-content"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));

        when(service.deleteMaterial(any(), eq(10L), eq(5L), eq(2), any(), any())).thenReturn(detail);
        mockMvc.perform(delete("/api/web/courses/10/materials/5").param("expectedVersion", "2"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));
        verify(service).deleteMaterial(any(), eq(10L), eq(5L), eq(2), any(), any());

        when(service.restoreMaterial(any(), eq(10L), eq(5L), any(), any())).thenReturn(detail);
        mockMvc.perform(post("/api/web/courses/10/materials/5/restore"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));
    }

    @Test
    void uploadsAndReplacesMultipartWithIdempotencyAndKnowledgePoints() throws Exception {
        when(service.uploadMaterial(any(), eq(10L), eq("第一章"), eq("说明"), eq("COURSEWARE"),
                eq(List.of(1L, 2L)), any(), eq("idem-upload"), any(), any()))
                .thenReturn(new MaterialUploadResultVO("5", "7"));
        MockMultipartFile file = new MockMultipartFile("file", "lecture.pdf", "application/pdf",
                new byte[]{'%', 'P', 'D', 'F'});

        mockMvc.perform(multipart("/api/web/courses/10/materials")
                        .file(file)
                        .param("name", "第一章")
                        .param("description", "说明")
                        .param("category", "COURSEWARE")
                        .param("knowledgePointIds", "1", "2")
                        .header("Idempotency-Key", "idem-upload"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.materialId").value("5"))
                .andExpect(jsonPath("$.data.versionId").value("7"));

        when(service.replaceMaterial(any(), eq(10L), eq(5L), eq(3), any(), eq("idem-replace"), any(), any()))
                .thenReturn(new MaterialUploadResultVO("5", "8"));
        MockMultipartFile replacement = new MockMultipartFile("file", "lecture-v2.pdf", "application/pdf",
                new byte[]{'%', 'P', 'D', 'F', '2'});
        mockMvc.perform(multipart("/api/web/courses/10/materials/5/replace")
                        .file(replacement)
                        .param("expectedVersion", "3")
                        .header("Idempotency-Key", "idem-replace"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.versionId").value("8"));

        verify(service).replaceMaterial(any(), eq(10L), eq(5L), eq(3), any(), eq("idem-replace"), any(),
                eq("/api/web/courses/10/materials/5/replace"));
    }

    @Test
    void validationAndServiceErrorsMapToExpectedResponses() throws Exception {
        mockMvc.perform(patch("/api/web/courses/10/materials/5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"缺少版本\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
        verify(service, never()).updateMaterial(any(), any(), any(), any(), any(), any());

        mockMvc.perform(get("/api/web/courses/10/materials").param("keyword", "k".repeat(101)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(patch("/api/web/courses/10/materials/5")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"expectedVersion\":1,\"unknown\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(0));
        ArgumentCaptor<MaterialUpdateBO> updateCaptor = ArgumentCaptor.forClass(MaterialUpdateBO.class);
        verify(service).updateMaterial(any(), eq(10L), eq(5L), updateCaptor.capture(), any(), any());
        assertTrue(updateCaptor.getValue().hasUnknownFields());
    }

    @Test
    void streamsOriginalWithFullAndPartialRangeHeaders() throws Exception {
        Path file = tempDir.resolve("original.txt");
        Files.writeString(file, "0123456789", StandardCharsets.UTF_8);

        when(service.downloadVersionOriginal(any(), eq(10L), eq(5L), eq(7L), isNull(), any(), any()))
                .thenReturn(new MaterialDownload(200, 10, 0, 9, "课件.txt", MaterialFileFormat.TXT, file));
        mockMvc.perform(get("/api/web/courses/10/materials/5/versions/7/original"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"__.txt\"; filename*=UTF-8''%E8%AF%BE%E4%BB%B6.txt"))
                .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "10"))
                .andExpect(content().bytes("0123456789".getBytes(StandardCharsets.UTF_8)));

        when(service.downloadVersionOriginal(any(), eq(10L), eq(5L), eq(7L), eq("bytes=2-5"), any(), any()))
                .thenReturn(new MaterialDownload(206, 10, 2, 5, "report.pdf", MaterialFileFormat.PDF, file));
        mockMvc.perform(get("/api/web/courses/10/materials/5/versions/7/original")
                        .header("Range", "bytes=2-5"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 2-5/10"))
                .andExpect(header().string(HttpHeaders.CONTENT_LENGTH, "4"))
                .andExpect(content().bytes("2345".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void returns416WithContentRangeAndJsonForUnsatisfiableRange() throws Exception {
        when(service.downloadVersionOriginal(any(), eq(10L), eq(5L), eq(7L), eq("bytes=50-60"), any(), any()))
                .thenReturn(new MaterialDownload(416, 10, 0, 0, "report.pdf", MaterialFileFormat.PDF, null));

        mockMvc.perform(get("/api/web/courses/10/materials/5/versions/7/original")
                        .header("Range", "bytes=50-60"))
                .andExpect(status().isRequestedRangeNotSatisfiable())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes */10"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.code").value(300110))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void missingPhysicalObjectBeforeHeadersBecomesOriginalMissingError() throws Exception {
        when(service.downloadVersionOriginal(any(), eq(10L), eq(5L), eq(7L), isNull(), any(), any()))
                .thenReturn(new MaterialDownload(200, 10, 0, 9, "report.pdf", MaterialFileFormat.PDF,
                        tempDir.resolve("gone.pdf")));

        mockMvc.perform(get("/api/web/courses/10/materials/5/versions/7/original"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(300109));
    }

    private static MaterialDetailVO detail(Long id) {
        return new MaterialDetailVO(String.valueOf(id), "第一章", null, "COURSEWARE", "TEACHER_ONLY", 1,
                false, null, null, null, null, "7", List.of(), List.of());
    }

    private static String preAuthorize(String methodName) {
        Method method = Arrays.stream(WebCourseMaterialController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow();
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, "missing @PreAuthorize on " + methodName);
        return annotation.value();
    }
}
