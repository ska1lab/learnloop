package cn.learnloop.web;

import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.ai.material.domain.bo.MobileMaterialPageQueryBO;
import cn.learnloop.system.ai.material.domain.enums.MaterialFileFormat;
import cn.learnloop.system.ai.material.domain.vo.MobileMaterialDetailVO;
import cn.learnloop.system.ai.material.domain.vo.MobileMaterialListItemVO;
import cn.learnloop.system.ai.material.service.IMobileCourseMaterialService;
import cn.learnloop.system.ai.material.service.MaterialDownload;
import cn.learnloop.web.controller.mobile.MobileCourseMaterialController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MobileCourseMaterialControllerTest {

    private IMobileCourseMaterialService service;
    private MockMvc mockMvc;

    @TempDir
    Path tempDir;

    @BeforeEach
    void setUp() {
        service = mock(IMobileCourseMaterialService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new MobileCourseMaterialController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresExplicitPreAuthorizeOnEveryEndpoint() {
        assertEquals("@ss.hasPermission('course:material:list')", preAuthorize("pageMaterials"));
        assertEquals("@ss.hasPermission('course:material:query')", preAuthorize("getMaterialDetail"));
        assertEquals("@ss.hasPermission('course:material:download')", preAuthorize("downloadOriginal"));
    }

    @Test
    void listsAndReadsVisibleMaterials() throws Exception {
        when(service.pageMaterials(any(), eq(10L), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(new MobileMaterialListItemVO(
                        "5", "第一章", "描述", "COURSEWARE", "7", 1, "lecture.pdf", "PDF", 100L, null)), 1L));

        mockMvc.perform(get("/api/mobile/courses/10/materials")
                        .param("keyword", "第一")
                        .param("category", "COURSEWARE")
                        .param("knowledgePointId", "3")
                        .param("pageNo", "2")
                        .param("pageSize", "15"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value("5"));

        ArgumentCaptor<MobileMaterialPageQueryBO> queryCaptor = ArgumentCaptor.forClass(MobileMaterialPageQueryBO.class);
        verify(service).pageMaterials(any(), eq(10L), queryCaptor.capture(), any(),
                eq("/api/mobile/courses/10/materials"));
        assertEquals("第一", queryCaptor.getValue().getKeyword());
        assertEquals("COURSEWARE", queryCaptor.getValue().getCategory());
        assertEquals(3L, queryCaptor.getValue().getKnowledgePointId());
        assertEquals(2, queryCaptor.getValue().getPageNo());
        assertEquals(15, queryCaptor.getValue().getPageSize());

        MobileMaterialDetailVO detail = new MobileMaterialDetailVO(
                "5", "第一章", "描述", "COURSEWARE", 1, "7", 1, "lecture.pdf", "PDF", 100L, null, List.of());
        when(service.getMaterialDetail(any(), eq(10L), eq(5L), any(), any())).thenReturn(detail);
        mockMvc.perform(get("/api/mobile/courses/10/materials/5"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.id").value("5"))
                .andExpect(jsonPath("$.data.currentVersionId").value("7"));
    }

    @Test
    void rejectsOverlongKeyword() throws Exception {
        mockMvc.perform(get("/api/mobile/courses/10/materials").param("keyword", "k".repeat(101)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void streamsPartialOriginalAndRangeError() throws Exception {
        Path file = tempDir.resolve("original.txt");
        Files.writeString(file, "abcdefghij", StandardCharsets.UTF_8);
        when(service.downloadVersionOriginal(any(), eq(10L), eq(5L), eq(7L), eq("bytes=0-3"), any(), any()))
                .thenReturn(new MaterialDownload(206, 10, 0, 3, "讲义.txt", MaterialFileFormat.TXT, file));

        mockMvc.perform(get("/api/mobile/courses/10/materials/5/versions/7/original")
                        .header("Range", "bytes=0-3"))
                .andExpect(status().isPartialContent())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes 0-3/10"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                .andExpect(header().string(HttpHeaders.ACCEPT_RANGES, "bytes"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(content().bytes("abcd".getBytes(StandardCharsets.UTF_8)));

        when(service.downloadVersionOriginal(any(), eq(10L), eq(5L), eq(7L), eq("bytes=99-"), any(), any()))
                .thenReturn(new MaterialDownload(416, 10, 0, 0, "讲义.txt", MaterialFileFormat.TXT, null));
        mockMvc.perform(get("/api/mobile/courses/10/materials/5/versions/7/original")
                        .header("Range", "bytes=99-"))
                .andExpect(status().isRequestedRangeNotSatisfiable())
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE, "bytes */10"))
                .andExpect(jsonPath("$.code").value(300110));
    }

    private static String preAuthorize(String methodName) {
        Method method = Arrays.stream(MobileCourseMaterialController.class.getDeclaredMethods())
                .filter(m -> m.getName().equals(methodName))
                .findFirst()
                .orElseThrow();
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, "missing @PreAuthorize on " + methodName);
        return annotation.value();
    }
}
