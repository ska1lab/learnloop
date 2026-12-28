package cn.learnloop.web;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.IndexErrorCodeConstants;
import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.ai.indexing.domain.bo.RebuildIndexBO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexExcludeResultVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexJobActionVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexOverviewVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagIndexPreviewVO;
import cn.learnloop.system.ai.indexing.domain.vo.RagRebuildResultVO;
import cn.learnloop.system.ai.indexing.service.IRagIndexService;
import cn.learnloop.system.ai.material.domain.vo.MaterialUploadResultVO;
import cn.learnloop.web.controller.web.WebCourseRagIndexController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebCourseRagIndexControllerTest {

    private IRagIndexService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(IRagIndexService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebCourseRagIndexController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresExplicitPreAuthorizeOnEveryEndpoint() throws Exception {
        assertEquals("@ss.hasPermission('course:rag:list')", preAuthorize("getOverview"));
        assertEquals("@ss.hasPermission('course:rag:list')", preAuthorize("getPreview"));
        assertEquals("@ss.hasPermission('course:rag:rebuild')", preAuthorize("rebuild"));
        assertEquals("@ss.hasPermission('course:rag:retry')", preAuthorize("retryJob"));
        assertEquals("@ss.hasPermission('course:rag:cancel')", preAuthorize("cancelJob"));
        assertEquals("@ss.hasPermission('course:rag:exclude')", preAuthorize("excludeTarget"));
        assertEquals("@ss.hasPermission('course:material:replace')", preAuthorize("restoreVersion"));
    }

    @Test
    void overviewSetsNoStoreAndReturnsOverview() throws Exception {
        RagIndexOverviewVO vo = RagIndexOverviewVO.builder()
                .state("READY")
                .targetCounts(new RagIndexOverviewVO.TargetCountsVO(0, 0, 0, 0, 0))
                .targets(List.of())
                .versions(List.of())
                .build();
        when(service.getOverview(isNull(), eq(10L), any(), any())).thenReturn(vo);

        mockMvc.perform(get("/api/web/courses/10/rag-index"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.state").value("READY"));
    }

    @Test
    void previewDelegatesIdsAndMapsUnavailableError() throws Exception {
        RagIndexPreviewVO preview = new RagIndexPreviewVO("7", "TXT", List.of(),
                new RagIndexPreviewVO.PreviewCoverageVO(null, null, List.of()), List.of());
        when(service.getPreview(isNull(), eq(10L), eq(3L), eq(7L), any(), any())).thenReturn(preview);

        mockMvc.perform(get("/api/web/courses/10/rag-index/materials/3/versions/7/preview"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.versionId").value("7"))
                .andExpect(jsonPath("$.data.format").value("TXT"));

        when(service.getPreview(isNull(), eq(10L), eq(3L), eq(8L), any(), any()))
                .thenThrow(new ServiceException(IndexErrorCodeConstants.INDEX_PREVIEW_NOT_AVAILABLE));
        mockMvc.perform(get("/api/web/courses/10/rag-index/materials/3/versions/8/preview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(300209));
    }

    @Test
    void rebuildPassesIdempotencyKeyAndPayload() throws Exception {
        when(service.rebuild(isNull(), eq(10L), any(), eq("key-1"), any(), any()))
                .thenReturn(new RagRebuildResultVO("COURSE", "READY", List.of("101")));

        mockMvc.perform(post("/api/web/courses/10/rag-index/rebuild")
                        .header("Idempotency-Key", "key-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"COURSE\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.scope").value("COURSE"))
                .andExpect(jsonPath("$.data.jobIds[0]").value("101"));

        ArgumentCaptor<RebuildIndexBO> captor = ArgumentCaptor.forClass(RebuildIndexBO.class);
        verify(service).rebuild(isNull(), eq(10L), captor.capture(), eq("key-1"), any(), any());
        assertEquals("COURSE", captor.getValue().getScope());
        assertNull(captor.getValue().getMaterialId());
    }

    @Test
    void rebuildAcceptsMaterialScopeAndMissingBody() throws Exception {
        when(service.rebuild(isNull(), eq(10L), any(), isNull(), any(), any()))
                .thenReturn(new RagRebuildResultVO("MATERIAL", "REBUILD_REQUIRED", List.of("102")));

        mockMvc.perform(post("/api/web/courses/10/rag-index/rebuild")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scope\":\"MATERIAL\",\"materialId\":\"5\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("REBUILD_REQUIRED"));
        mockMvc.perform(post("/api/web/courses/10/rag-index/rebuild"))
                .andExpect(status().isOk());
    }

    @Test
    void retryCancelExcludeAndRestoreDelegateWithNoStore() throws Exception {
        when(service.retryJob(isNull(), eq(10L), eq(55L), any(), any()))
                .thenReturn(new RagIndexJobActionVO("56", "PENDING", "9"));
        when(service.cancelJob(isNull(), eq(10L), eq(55L), any(), any()))
                .thenReturn(new RagIndexJobActionVO("55", "CANCELLED", "9"));
        when(service.excludeTarget(isNull(), eq(10L), eq(77L), any(), any()))
                .thenReturn(new RagIndexExcludeResultVO("77", "EXCLUDED", "READY"));
        when(service.restoreVersion(isNull(), eq(10L), eq(3L), eq(7L), eq("restore-1"), any(), any()))
                .thenReturn(new MaterialUploadResultVO("3", "9"));

        mockMvc.perform(post("/api/web/courses/10/rag-index/jobs/55/retry"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.jobId").value("56"))
                .andExpect(jsonPath("$.data.status").value("PENDING"));
        mockMvc.perform(post("/api/web/courses/10/rag-index/jobs/55/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));
        mockMvc.perform(post("/api/web/courses/10/rag-index/rebuild/targets/77/exclude"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.targetState").value("EXCLUDED"))
                .andExpect(jsonPath("$.data.courseState").value("READY"));
        mockMvc.perform(post("/api/web/courses/10/rag-index/materials/3/versions/7/restore")
                        .header("Idempotency-Key", "restore-1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.materialId").value("3"))
                .andExpect(jsonPath("$.data.versionId").value("9"));
    }

    @Test
    void serviceErrorsMapThroughGlobalHandler() throws Exception {
        when(service.getOverview(isNull(), eq(10L), any(), any()))
                .thenThrow(new ServiceException(GlobalErrorCodeConstants.FORBIDDEN));
        when(service.retryJob(isNull(), eq(10L), eq(55L), any(), any()))
                .thenThrow(new ServiceException(IndexErrorCodeConstants.INDEX_JOB_STATE_CONFLICT));

        mockMvc.perform(get("/api/web/courses/10/rag-index"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
        mockMvc.perform(post("/api/web/courses/10/rag-index/jobs/55/retry"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(300205));
    }

    private static String preAuthorize(String methodName) throws Exception {
        Method method = null;
        for (Method candidate : WebCourseRagIndexController.class.getDeclaredMethods()) {
            if (candidate.getName().equals(methodName)) {
                method = candidate;
                break;
            }
        }
        assertNotNull(method, "missing controller method " + methodName);
        PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
        assertNotNull(annotation, "missing @PreAuthorize on " + methodName);
        return annotation.value();
    }
}
