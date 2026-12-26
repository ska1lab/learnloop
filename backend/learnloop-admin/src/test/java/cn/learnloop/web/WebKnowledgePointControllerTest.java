package cn.learnloop.web;

import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.course.domain.knowledge.CreateKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.KnowledgePointDetailVO;
import cn.learnloop.system.course.domain.knowledge.KnowledgeTreeQueryBO;
import cn.learnloop.system.course.domain.knowledge.KnowledgeTreeVO;
import cn.learnloop.system.course.domain.knowledge.MoveKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointPrerequisitesBO;
import cn.learnloop.system.course.domain.knowledge.UpdateKnowledgePointStatusBO;
import cn.learnloop.system.course.service.knowledge.IKnowledgePointService;
import cn.learnloop.web.controller.web.WebKnowledgePointController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebKnowledgePointControllerTest {

    private IKnowledgePointService knowledgePointService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        knowledgePointService = mock(IKnowledgePointService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebKnowledgePointController(knowledgePointService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresAllEightExplicitPreAuthorizeAnnotations() throws Exception {
        Method list = WebKnowledgePointController.class.getMethod(
                "listKnowledgeTree", Long.class, KnowledgeTreeQueryBO.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:knowledge:list')", list.getAnnotation(PreAuthorize.class).value());

        Method query = WebKnowledgePointController.class.getMethod(
                "getKnowledgePointDetail", Long.class, Long.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:knowledge:query')", query.getAnnotation(PreAuthorize.class).value());

        Method create = WebKnowledgePointController.class.getMethod(
                "createKnowledgePoint", Long.class, CreateKnowledgePointBO.class, String.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:knowledge:create')", create.getAnnotation(PreAuthorize.class).value());

        Method update = WebKnowledgePointController.class.getMethod(
                "updateKnowledgePoint", Long.class, Long.class, UpdateKnowledgePointBO.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:knowledge:update')", update.getAnnotation(PreAuthorize.class).value());

        Method move = WebKnowledgePointController.class.getMethod(
                "moveKnowledgePoint", Long.class, Long.class, MoveKnowledgePointBO.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:knowledge:move')", move.getAnnotation(PreAuthorize.class).value());

        Method prereq = WebKnowledgePointController.class.getMethod(
                "updatePrerequisites", Long.class, Long.class, UpdateKnowledgePointPrerequisitesBO.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:knowledge:prerequisite')", prereq.getAnnotation(PreAuthorize.class).value());

        Method status = WebKnowledgePointController.class.getMethod(
                "updateStatus", Long.class, Long.class, UpdateKnowledgePointStatusBO.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:knowledge:status')", status.getAnnotation(PreAuthorize.class).value());

        Method del = WebKnowledgePointController.class.getMethod(
                "deleteKnowledgePoint", Long.class, Long.class, Integer.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:knowledge:delete')", del.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    void setsNoStoreHeadersAndDelegatesAllEndpoints() throws Exception {
        KnowledgeTreeVO tree = new KnowledgeTreeVO();
        tree.setCourseId("10");
        tree.setCourseStatus("ONGOING");
        tree.setWritable(true);
        when(knowledgePointService.listKnowledgeTree(any(), eq(10L), any(), any(), any())).thenReturn(tree);

        mockMvc.perform(get("/api/web/courses/10/knowledge-points"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.courseId").value("10"));

        KnowledgePointDetailVO detail = new KnowledgePointDetailVO();
        detail.setId("99");
        detail.setCourseId("10");
        detail.setName("基础查询");
        detail.setNodeType("POINT");
        detail.setVersion(1);
        when(knowledgePointService.createKnowledgePoint(any(), eq(10L), any(), eq("idem-1"), any(), any()))
                .thenReturn(detail);

        mockMvc.perform(post("/api/web/courses/10/knowledge-points")
                        .header("Idempotency-Key", "idem-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeType\":\"POINT\",\"name\":\"基础查询\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.id").value("99"));

        when(knowledgePointService.updateKnowledgePoint(any(), eq(10L), eq(99L), any(), any(), any()))
                .thenReturn(detail);
        mockMvc.perform(patch("/api/web/courses/10/knowledge-points/99")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1,\"name\":\"基础查询修订\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

        when(knowledgePointService.moveKnowledgePoint(any(), eq(10L), eq(99L), any(), any(), any()))
                .thenReturn(detail);
        mockMvc.perform(put("/api/web/courses/10/knowledge-points/99/position")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1,\"targetParentId\":null,\"targetIndex\":0}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

        when(knowledgePointService.updatePrerequisites(any(), eq(10L), eq(99L), any(), any(), any()))
                .thenReturn(detail);
        mockMvc.perform(put("/api/web/courses/10/knowledge-points/99/prerequisites")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1,\"pointIds\":[]}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

        when(knowledgePointService.updateStatus(any(), eq(10L), eq(99L), any(), any(), any()))
                .thenReturn(detail);
        mockMvc.perform(put("/api/web/courses/10/knowledge-points/99/status")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"version\":1,\"status\":\"ARCHIVED\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"));

        mockMvc.perform(delete("/api/web/courses/10/knowledge-points/99?version=1"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));
        verify(knowledgePointService).deleteKnowledgePoint(any(), eq(10L), eq(99L), eq(1), any(), any());
    }

    @Test
    void rejectsInvalidParametersBeforeCallingService() throws Exception {
        mockMvc.perform(post("/api/web/courses/10/knowledge-points")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"nodeType\":\"\",\"name\":\"\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));

        mockMvc.perform(delete("/api/web/courses/10/knowledge-points/99"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(400));
    }
}
