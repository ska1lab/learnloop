package cn.learnloop.web;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.QaErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationDetailVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationStartVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationSummaryVO;
import cn.learnloop.system.ai.qa.domain.vo.QaFeedbackVO;
import cn.learnloop.system.ai.qa.domain.vo.QaTurnVO;
import cn.learnloop.system.ai.qa.service.IQaService;
import cn.learnloop.web.controller.mobile.MobileCourseQaController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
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

class MobileCourseQaControllerTest {

    private IQaService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(IQaService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new MobileCourseQaController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresExplicitPreAuthorizeAndNoRetrievalDiagnosticEndpoint() throws Exception {
        assertEquals("@ss.hasPermission('course:qa:list')", preAuthorize("listConversations"));
        assertEquals("@ss.hasPermission('course:qa:ask')", preAuthorize("createConversation"));
        assertEquals("@ss.hasPermission('course:qa:query')", preAuthorize("getConversation"));
        assertEquals("@ss.hasPermission('course:qa:update')", preAuthorize("renameConversation"));
        assertEquals("@ss.hasPermission('course:qa:delete')", preAuthorize("deleteConversation"));
        assertEquals("@ss.hasPermission('course:qa:ask')", preAuthorize("submitTurn"));
        assertEquals("@ss.hasPermission('course:qa:query')", preAuthorize("getTurn"));
        assertEquals("@ss.hasPermission('course:qa:cancel')", preAuthorize("cancelTurn"));
        assertEquals("@ss.hasPermission('course:qa:query')", preAuthorize("getCitation"));
        assertEquals("@ss.hasPermission('course:qa:feedback')", preAuthorize("submitFeedback"));
        assertEquals("@ss.hasPermission('course:qa:feedback')", preAuthorize("withdrawFeedback"));
        boolean hasDiagnostic = false;
        for (Method method : MobileCourseQaController.class.getDeclaredMethods()) {
            if (method.getName().contains("Retrieval")) {
                hasDiagnostic = true;
            }
        }
        assertEquals(false, hasDiagnostic);
    }

    @Test
    void mobileFeedbackEndpointsDelegateWithNoStore() throws Exception {
        QaFeedbackVO feedback = new QaFeedbackVO();
        feedback.setRating("UNHELPFUL");
        feedback.setReasonCode("INACCURATE");
        when(service.submitFeedback(isNull(), eq(20L), eq(11L), eq(21L), any(), any(), any()))
                .thenReturn(feedback);

        mockMvc.perform(put("/api/mobile/courses/20/conversations/11/turns/21/feedback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":\"UNHELPFUL\",\"reasonCode\":\"INACCURATE\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.reasonCode").value("INACCURATE"));

        mockMvc.perform(delete("/api/mobile/courses/20/conversations/11/turns/21/feedback"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(service).withdrawFeedback(isNull(), eq(20L), eq(11L), eq(21L), any(), any());
    }

    @Test
    void mobileConversationFlowDelegatesWithNoStore() throws Exception {
        QaConversationSummaryVO summary = new QaConversationSummaryVO();
        summary.setId("11");
        when(service.listConversations(isNull(), eq(20L), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(summary), 1L));
        QaTurnVO turn = new QaTurnVO();
        turn.setId("21");
        when(service.createConversation(isNull(), eq(20L), any(), eq("m-create"), any(), any()))
                .thenReturn(new QaConversationStartVO(summary, turn));
        when(service.getConversation(isNull(), eq(20L), eq(11L), any(), any()))
                .thenReturn(new QaConversationDetailVO(summary, List.of(turn)));
        when(service.renameConversation(isNull(), eq(20L), eq(11L), any(), any(), any()))
                .thenReturn(summary);
        when(service.submitTurn(isNull(), eq(20L), eq(11L), any(), eq("m-ask"), any(), any()))
                .thenReturn(turn);
        when(service.getTurn(isNull(), eq(20L), eq(11L), eq(21L), any(), any())).thenReturn(turn);
        when(service.cancelTurn(isNull(), eq(20L), eq(11L), eq(21L), any(), any())).thenReturn(turn);

        mockMvc.perform(get("/api/mobile/courses/20/conversations"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.total").value(1));
        mockMvc.perform(post("/api/mobile/courses/20/conversations")
                        .header("Idempotency-Key", "m-create")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"什么是索引？\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.turn.id").value("21"));
        mockMvc.perform(get("/api/mobile/courses/20/conversations/11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.turns[0].id").value("21"));
        mockMvc.perform(patch("/api/mobile/courses/20/conversations/11")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"复习\"}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(post("/api/mobile/courses/20/conversations/11/turns")
                        .header("Idempotency-Key", "m-ask")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"为什么？\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/mobile/courses/20/conversations/11/turns/21"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/mobile/courses/20/conversations/11/turns/21/cancel"))
                .andExpect(status().isOk());
        mockMvc.perform(delete("/api/mobile/courses/20/conversations/11"))
                .andExpect(status().isOk());
        verify(service).deleteConversation(isNull(), eq(20L), eq(11L), any(), any());
    }

    @Test
    void serviceErrorsMapThroughGlobalHandler() throws Exception {
        when(service.getConversation(isNull(), eq(20L), eq(11L), any(), any()))
                .thenThrow(new ServiceException(QaErrorCodeConstants.QA_CONVERSATION_NOT_FOUND));
        mockMvc.perform(get("/api/mobile/courses/20/conversations/11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(300401));
    }

    private static String preAuthorize(String methodName) throws Exception {
        Method method = null;
        for (Method candidate : MobileCourseQaController.class.getDeclaredMethods()) {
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
