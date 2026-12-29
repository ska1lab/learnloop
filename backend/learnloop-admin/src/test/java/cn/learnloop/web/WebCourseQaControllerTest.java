package cn.learnloop.web;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.common.exception.enums.QaErrorCodeConstants;
import cn.learnloop.common.pojo.PageResult;
import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.ai.qa.domain.bo.QaCreateConversationBO;
import cn.learnloop.system.ai.qa.domain.vo.CourseQaQualityVO;
import cn.learnloop.system.ai.qa.domain.vo.QaCitationDetailVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationDetailVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationStartVO;
import cn.learnloop.system.ai.qa.domain.vo.QaConversationSummaryVO;
import cn.learnloop.system.ai.qa.domain.vo.QaFeedbackVO;
import cn.learnloop.system.ai.qa.domain.vo.QaRetrievalTestVO;
import cn.learnloop.system.ai.qa.domain.vo.QaTurnVO;
import cn.learnloop.system.ai.qa.service.ICourseQaQualityService;
import cn.learnloop.system.ai.qa.service.IQaService;
import cn.learnloop.web.controller.web.WebCourseQaController;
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

class WebCourseQaControllerTest {

    private IQaService service;
    private ICourseQaQualityService qualityService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(IQaService.class);
        qualityService = mock(ICourseQaQualityService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebCourseQaController(service, qualityService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresExplicitPreAuthorizeOnEveryEndpoint() throws Exception {
        assertEquals("@ss.hasPermission('course:qa:list')", preAuthorize("listConversations"));
        assertEquals("@ss.hasPermission('course:qa:ask')", preAuthorize("createConversation"));
        assertEquals("@ss.hasPermission('course:qa:query')", preAuthorize("getConversation"));
        assertEquals("@ss.hasPermission('course:qa:update')", preAuthorize("renameConversation"));
        assertEquals("@ss.hasPermission('course:qa:delete')", preAuthorize("deleteConversation"));
        assertEquals("@ss.hasPermission('course:qa:ask')", preAuthorize("submitTurn"));
        assertEquals("@ss.hasPermission('course:qa:query')", preAuthorize("getTurn"));
        assertEquals("@ss.hasPermission('course:qa:cancel')", preAuthorize("cancelTurn"));
        assertEquals("@ss.hasPermission('course:qa:query')", preAuthorize("getCitation"));
        assertEquals("@ss.hasPermission('course:rag:test')", preAuthorize("runRetrievalTest"));
        assertEquals("@ss.hasPermission('course:qa:feedback')", preAuthorize("submitFeedback"));
        assertEquals("@ss.hasPermission('course:qa:feedback')", preAuthorize("withdrawFeedback"));
        assertEquals("@ss.hasPermission('course:qa:quality')", preAuthorize("getCourseQuality"));
    }

    @Test
    void feedbackAndQualityEndpointsDelegateWithNoStore() throws Exception {
        QaFeedbackVO feedback = new QaFeedbackVO();
        feedback.setRating("HELPFUL");
        feedback.setVersion(1);
        when(service.submitFeedback(isNull(), eq(10L), eq(11L), eq(12L), any(), any(), any()))
                .thenReturn(feedback);
        CourseQaQualityVO quality = new CourseQaQualityVO();
        quality.setPreset("LAST_7_DAYS");
        when(qualityService.getCourseQuality(isNull(), eq(10L), any(), any(), any()))
                .thenReturn(quality);

        mockMvc.perform(put("/api/web/courses/10/conversations/11/turns/12/feedback")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":\"HELPFUL\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.rating").value("HELPFUL"));

        mockMvc.perform(delete("/api/web/courses/10/conversations/11/turns/12/feedback"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"));
        verify(service).withdrawFeedback(isNull(), eq(10L), eq(11L), eq(12L), any(), any());

        mockMvc.perform(get("/api/web/courses/10/qa-quality").param("preset", "LAST_7_DAYS"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.preset").value("LAST_7_DAYS"));
    }

    @Test
    void listsConversationsWithNoStoreAndPageResult() throws Exception {
        QaConversationSummaryVO summary = new QaConversationSummaryVO();
        summary.setId("11");
        summary.setTitle("TCP 有哪些机制？");
        when(service.listConversations(isNull(), eq(10L), any(), any(), any()))
                .thenReturn(new PageResult<>(List.of(summary), 1L));

        mockMvc.perform(get("/api/web/courses/10/conversations").param("pageNo", "1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(header().string("Pragma", "no-cache"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.list[0].id").value("11"));
    }

    @Test
    void createsConversationWithIdempotencyKeyAndPayload() throws Exception {
        QaConversationSummaryVO summary = new QaConversationSummaryVO();
        summary.setId("11");
        QaTurnVO turn = new QaTurnVO();
        turn.setId("21");
        turn.setExecutionStatus("PENDING");
        when(service.createConversation(isNull(), eq(10L), any(), eq("create-1"), any(), any()))
                .thenReturn(new QaConversationStartVO(summary, turn));

        mockMvc.perform(post("/api/web/courses/10/conversations")
                        .header("Idempotency-Key", "create-1")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"TCP 是什么？\",\"scope\":{\"type\":\"ALL_COURSE\"}}"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.conversation.id").value("11"))
                .andExpect(jsonPath("$.data.turn.id").value("21"));

        org.mockito.ArgumentCaptor<QaCreateConversationBO> captor =
                org.mockito.ArgumentCaptor.forClass(QaCreateConversationBO.class);
        verify(service).createConversation(isNull(), eq(10L), captor.capture(), eq("create-1"), any(), any());
        assertEquals("TCP 是什么？", captor.getValue().getQuestion());
        assertEquals("ALL_COURSE", captor.getValue().getScope().getType());
    }

    @Test
    void conversationTurnCancelCitationAndRetrievalEndpointsDelegate() throws Exception {
        QaConversationDetailVO detail = new QaConversationDetailVO(new QaConversationSummaryVO(), List.of());
        when(service.getConversation(isNull(), eq(10L), eq(11L), any(), any())).thenReturn(detail);
        when(service.renameConversation(isNull(), eq(10L), eq(11L), any(), any(), any()))
                .thenReturn(new QaConversationSummaryVO());
        QaTurnVO turn = new QaTurnVO();
        turn.setId("21");
        when(service.submitTurn(isNull(), eq(10L), eq(11L), any(), eq("ask-1"), any(), any()))
                .thenReturn(turn);
        when(service.getTurn(isNull(), eq(10L), eq(11L), eq(21L), any(), any())).thenReturn(turn);
        when(service.cancelTurn(isNull(), eq(10L), eq(11L), eq(21L), any(), any())).thenReturn(turn);
        QaCitationDetailVO citation = new QaCitationDetailVO();
        citation.setId("31");
        when(service.getCitation(isNull(), eq(10L), eq(11L), eq(21L), eq(31L), eq("PREV"), any(), any()))
                .thenReturn(citation);
        QaRetrievalTestVO diagnostic = new QaRetrievalTestVO();
        diagnostic.setStatus("READY");
        when(service.runRetrievalTest(isNull(), eq(10L), any(), any(), any())).thenReturn(diagnostic);

        mockMvc.perform(get("/api/web/courses/10/conversations/11"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.code").value(0));
        mockMvc.perform(patch("/api/web/courses/10/conversations/11")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"新标题\"}"))
                .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"));
        mockMvc.perform(delete("/api/web/courses/10/conversations/11"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/web/courses/10/conversations/11/turns")
                        .header("Idempotency-Key", "ask-1")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"question\":\"继续\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value("21"));
        mockMvc.perform(get("/api/web/courses/10/conversations/11/turns/21"))
                .andExpect(status().isOk());
        mockMvc.perform(post("/api/web/courses/10/conversations/11/turns/21/cancel"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/web/courses/10/conversations/11/turns/21/citations/31")
                        .param("expand", "PREV"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.id").value("31"));
        mockMvc.perform(post("/api/web/courses/10/retrieval-tests")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"question\":\"TCP 重传\",\"scope\":{\"type\":\"ALL_COURSE\"}}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("READY"));
        verify(service).deleteConversation(isNull(), eq(10L), eq(11L), any(), any());
    }

    @Test
    void serviceErrorsMapThroughGlobalHandler() throws Exception {
        when(service.getTurn(isNull(), eq(10L), eq(11L), eq(21L), any(), any()))
                .thenThrow(new ServiceException(QaErrorCodeConstants.QA_TURN_NOT_FOUND));
        when(service.runRetrievalTest(isNull(), eq(10L), any(), any(), any()))
                .thenThrow(new ServiceException(GlobalErrorCodeConstants.FORBIDDEN));
        mockMvc.perform(get("/api/web/courses/10/conversations/11/turns/21"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(300402));
        mockMvc.perform(post("/api/web/courses/10/retrieval-tests")
                        .contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    private static String preAuthorize(String methodName) throws Exception {
        Method method = null;
        for (Method candidate : WebCourseQaController.class.getDeclaredMethods()) {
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
