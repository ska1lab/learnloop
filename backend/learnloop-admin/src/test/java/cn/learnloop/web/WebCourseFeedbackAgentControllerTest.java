package cn.learnloop.web;

import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.agent.domain.bo.AgentFeedbackConfirmBO;
import cn.learnloop.system.agent.domain.bo.AgentFeedbackGenerateBO;
import cn.learnloop.system.agent.domain.vo.AgentDraftVO;
import cn.learnloop.system.agent.domain.vo.AgentFeedbackDecisionVO;
import cn.learnloop.system.agent.service.IAgentFeedbackService;
import cn.learnloop.web.controller.web.WebCourseFeedbackAgentController;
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
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebCourseFeedbackAgentControllerTest {

    private IAgentFeedbackService feedbackService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        feedbackService = mock(IAgentFeedbackService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebCourseFeedbackAgentController(feedbackService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresDualPermissionForGenerationConfirmationAndRegeneration() throws Exception {
        String both = "@ss.hasPermission('course:agent:feedback:generate') and @ss.hasPermission('course:task:grade')";
        Method generate = WebCourseFeedbackAgentController.class.getMethod(
                "generateFeedbackDraft", Long.class, AgentFeedbackGenerateBO.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals(both, generate.getAnnotation(PreAuthorize.class).value());
        Method confirm = WebCourseFeedbackAgentController.class.getMethod(
                "confirmFeedbackDraft", Long.class, Long.class, AgentFeedbackConfirmBO.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals(both, confirm.getAnnotation(PreAuthorize.class).value());
        Method reject = WebCourseFeedbackAgentController.class.getMethod(
                "rejectFeedbackDraft", Long.class, Long.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:agent:feedback:generate')",
                reject.getAnnotation(PreAuthorize.class).value());
        Method regenerate = WebCourseFeedbackAgentController.class.getMethod(
                "regenerateFeedbackDraft", Long.class, Long.class,
                jakarta.servlet.http.HttpServletRequest.class, jakarta.servlet.http.HttpServletResponse.class);
        assertEquals(both, regenerate.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    void generatesFeedbackDraftWithNoStoreAndStrictPayload() throws Exception {
        AgentDraftVO vo = new AgentDraftVO();
        vo.setId("501");
        vo.setScene("SUBMISSION_FEEDBACK");
        vo.setStatus("PENDING");
        vo.setOriginalFeedback("建议补充异常流程");
        when(feedbackService.generateFeedbackDraft(isNull(), eq(10L), any(), any(), any())).thenReturn(vo);

        mockMvc.perform(post("/api/web/courses/10/agent/feedback-generations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"taskId\":\"20\",\"submissionId\":\"301\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.id").value("501"))
                .andExpect(jsonPath("$.data.status").value("PENDING"));

        AgentFeedbackDecisionVO decision = new AgentFeedbackDecisionVO();
        decision.setDraftId("501");
        decision.setStatus("ACCEPTED");
        decision.setEvaluationId("701");
        when(feedbackService.confirmFeedbackDraft(isNull(), eq(10L), eq(501L), any(), any(), any()))
                .thenReturn(decision);
        mockMvc.perform(post("/api/web/courses/10/agent/feedback-drafts/501/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":88,\"feedback\":\"继续完善\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"))
                .andExpect(jsonPath("$.data.evaluationId").value("701"));
    }
}
