package cn.learnloop.web;

import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.agent.domain.bo.AgentDraftConfirmBO;
import cn.learnloop.system.agent.domain.bo.AgentTaskGenerateBO;
import cn.learnloop.system.agent.domain.vo.AgentDraftDecisionVO;
import cn.learnloop.system.agent.domain.vo.AgentDraftVO;
import cn.learnloop.system.agent.service.IAgentService;
import cn.learnloop.web.controller.web.WebCourseAgentController;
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
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebCourseAgentControllerTest {

    private IAgentService agentService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        agentService = mock(IAgentService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebCourseAgentController(agentService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresExplicitPreAuthorizeOnEveryEndpoint() throws Exception {
        Method generate = WebCourseAgentController.class.getMethod(
                "generateTaskDraft", Long.class, AgentTaskGenerateBO.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:agent:task:generate')",
                generate.getAnnotation(PreAuthorize.class).value());

        Method confirm = WebCourseAgentController.class.getMethod(
                "confirmDraft", Long.class, Long.class, AgentDraftConfirmBO.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:agent:task:generate') and @ss.hasPermission('course:task:create')",
                confirm.getAnnotation(PreAuthorize.class).value());

        Method reject = WebCourseAgentController.class.getMethod(
                "rejectDraft", Long.class, Long.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:agent:task:generate')",
                reject.getAnnotation(PreAuthorize.class).value());

        Method regenerate = WebCourseAgentController.class.getMethod(
                "regenerateTaskDraft", Long.class, Long.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:agent:task:generate')",
                regenerate.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    void generatesDraftWithNoStoreAndStrictPayload() throws Exception {
        AgentDraftVO vo = new AgentDraftVO();
        vo.setId("21");
        vo.setStatus("PENDING");
        vo.setOriginalTitle("任务标题");
        when(agentService.generateTaskDraft(isNull(), eq(10L), any(), any(), any())).thenReturn(vo);

        mockMvc.perform(post("/api/web/courses/10/agent/task-generations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"pointId\":\"5\",\"requirement\":\"设计预习任务\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value("21"))
                .andExpect(jsonPath("$.data.status").value("PENDING"));

        org.mockito.ArgumentCaptor<AgentTaskGenerateBO> captor =
                org.mockito.ArgumentCaptor.forClass(AgentTaskGenerateBO.class);
        verify(agentService).generateTaskDraft(isNull(), eq(10L), captor.capture(), any(), any());
        assertEquals("5", captor.getValue().getPointId());
        assertEquals("设计预习任务", captor.getValue().getRequirement());
    }

    @Test
    void confirmsRejectsAndRegeneratesWithNoStore() throws Exception {
        AgentDraftDecisionVO confirmed = new AgentDraftDecisionVO();
        confirmed.setDraftId("21");
        confirmed.setStatus("ACCEPTED");
        confirmed.setTaskId("88");
        when(agentService.confirmDraft(isNull(), eq(10L), eq(21L), any(), any(), any()))
                .thenReturn(confirmed);
        AgentDraftDecisionVO rejected = new AgentDraftDecisionVO();
        rejected.setDraftId("22");
        rejected.setStatus("REJECTED");
        when(agentService.rejectDraft(isNull(), eq(10L), eq(22L), any(), any()))
                .thenReturn(rejected);
        AgentDraftVO regenerated = new AgentDraftVO();
        regenerated.setId("23");
        regenerated.setStatus("PENDING");
        when(agentService.regenerateTaskDraft(isNull(), eq(10L), eq(21L), any(), any()))
                .thenReturn(regenerated);

        mockMvc.perform(post("/api/web/courses/10/agent/drafts/21/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"任务标题\",\"instructions\":\"任务说明\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.taskId").value("88"));

        mockMvc.perform(post("/api/web/courses/10/agent/drafts/22/reject"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.status").value("REJECTED"));

        mockMvc.perform(post("/api/web/courses/10/agent/drafts/21/regenerate"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.id").value("23"));
    }
}
