package cn.learnloop.web;

import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.agent.summary.IClassSummaryAgentService;
import cn.learnloop.system.agent.summary.IClassSummaryAgentService.ClassSummaryDecisionVO;
import cn.learnloop.system.agent.summary.IClassSummaryAgentService.ClassSummaryDraftVO;
import cn.learnloop.system.agent.summary.IClassSummaryAgentService.ClassSummaryLatestVO;
import cn.learnloop.system.agent.summary.IClassSummaryAgentService.ClassSummaryStateVO;
import cn.learnloop.system.agent.summary.SummaryRequest;
import cn.learnloop.web.controller.web.WebCourseClassSummaryController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebCourseClassSummaryControllerTest {

    private static final String BOTH =
            "@ss.hasPermission('course:agent:summary:generate') and @ss.hasPermission('course:analytics:query')";

    private IClassSummaryAgentService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(IClassSummaryAgentService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebCourseClassSummaryController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresDualPermissionOnEveryEndpoint() throws Exception {
        for (Method method : WebCourseClassSummaryController.class.getDeclaredMethods()) {
            if (List.of("state", "generate", "confirm", "reject", "regenerate").contains(method.getName())) {
                assertEquals(BOTH, method.getAnnotation(PreAuthorize.class).value(), method.getName());
            }
        }
    }

    @Test
    void delegatesSummaryEndpointsWithNoStoreAndStrictPayload() throws Exception {
        ClassSummaryDraftVO draft = new ClassSummaryDraftVO("9", "10", "CLASS_SUMMARY", "PENDING",
                "原始摘要", null, false, "2026-12-30T00:00:00Z", "M2.4-v1", "LIVE",
                null, "2026-12-31T00:00:00Z", "2026-12-30T00:00:00Z", null, null, "TEACHER", "仅教师可见");
        when(service.state(any())).thenReturn(new ClassSummaryStateVO(
                new ClassSummaryLatestVO("8", "最近摘要", true, "2026-12-29T00:00:00Z",
                        "2026-12-29T00:00:00Z", "M2.4-v1", "LIVE"), draft));
        when(service.generate(any())).thenReturn(draft);
        when(service.confirm(any(SummaryRequest.class), eq(9L), any())).thenReturn(
                new ClassSummaryDecisionVO("9", "ACCEPTED", true, "2026-12-30T01:00:00Z", "编辑后摘要"));
        when(service.reject(any(SummaryRequest.class), eq(9L))).thenReturn(
                new ClassSummaryDecisionVO("9", "REJECTED", false, "2026-12-30T01:00:00Z", "原始摘要"));
        when(service.regenerate(any(SummaryRequest.class), eq(9L))).thenReturn(
                new ClassSummaryDraftVO("10", "10", "CLASS_SUMMARY", "PENDING",
                        "新摘要", null, false, "2026-12-30T00:00:00Z", "M2.4-v1", "LIVE",
                        null, "2026-12-31T00:00:00Z", "2026-12-30T00:00:00Z", null, null, "TEACHER", "仅教师可见"));

        mockMvc.perform(get("/api/web/courses/10/agent/class-summary"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.latest.summary").value("最近摘要"))
                .andExpect(jsonPath("$.data.pendingDraft.id").value("9"));

        mockMvc.perform(post("/api/web/courses/10/agent/class-summary-generations"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.id").value("9"));

        mockMvc.perform(post("/api/web/courses/10/agent/class-summary-drafts/9/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"summary\":\"编辑后摘要\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.summary").value("编辑后摘要"));

        mockMvc.perform(post("/api/web/courses/10/agent/class-summary-drafts/9/reject"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));

        mockMvc.perform(post("/api/web/courses/10/agent/class-summary-drafts/9/regenerate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("10"));
    }
}
