package cn.learnloop.web;

import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.agent.plan.IStudyPlanAgentService;
import cn.learnloop.system.agent.plan.IStudyPlanService;
import cn.learnloop.web.controller.mobile.MobileStudyPlanController;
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
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class MobileStudyPlanControllerTest {
    private IStudyPlanService plans;
    private IStudyPlanAgentService agent;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        plans = mock(IStudyPlanService.class);
        agent = mock(IStudyPlanAgentService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new MobileStudyPlanController(plans, agent))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresPlanAndAiPermissionsOnEveryEndpoint() throws Exception {
        assertEquals("@ss.hasPermission('course:plan:manage')",
                MobileStudyPlanController.class.getAnnotation(PreAuthorize.class).value());
        String ai = "@ss.hasPermission('course:plan:manage') and @ss.hasPermission('course:agent:plan:generate')";
        for (Method method : MobileStudyPlanController.class.getDeclaredMethods()) {
            PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
            if (List.of("generate", "adjust", "confirm", "reject", "regenerate").contains(method.getName())) {
                assertEquals(ai, annotation.value(), method.getName());
            }
        }
    }

    @Test
    void delegatesPlanReadsWritesAndDecisionsWithNoStore() throws Exception {
        when(plans.get(any())).thenReturn(new IStudyPlanService.ListVO(false, null, null, null));
        when(plans.updateShare(any(), any())).thenReturn(new IStudyPlanService.ShareVO("3", true));
        when(agent.generate(any(), any())).thenReturn(new IStudyPlanService.PlanDraftVO("9", "PLAN_GENERATION",
                "PENDING", false, "目标", 60, "2026-12-30", "2027-01-05", List.of(), "理由", null, null,
                "2026-12-31T00:00:00Z", false));
        when(agent.adjust(any(), any())).thenReturn(new IStudyPlanService.PlanDraftVO(null, "PLAN_ADJUSTMENT",
                null, true, "目标", 60, "2026-12-30", "2027-01-05", List.of(), "无需调整", null, null, null, false));
        when(agent.confirm(any(), eq(9L), any())).thenReturn(new IStudyPlanAgentService.PlanDecisionVO(
                "9", "ACCEPTED", false, "3", 1, "2026-12-31T00:00:00Z"));
        when(agent.reject(any(), eq(9L))).thenReturn(new IStudyPlanAgentService.PlanDecisionVO(
                "9", "REJECTED", false, null, null, "2026-12-31T00:00:00Z"));
        when(agent.regenerate(any(), eq(9L))).thenReturn(new IStudyPlanService.PlanDraftVO("10",
                "PLAN_GENERATION", "PENDING", false, "目标", 60, "2026-12-30", "2027-01-05", List.of(),
                "理由", null, null, "2026-12-31T00:00:00Z", false));
        when(plans.completeItem(any(), eq(5L), any())).thenReturn(new IStudyPlanService.PlanItemVO(
                "5", "2026-12-30", "复习", 30, "POINT", null, "7", true, "2026-12-30T01:00:00Z", 2, true));

        mockMvc.perform(get("/api/mobile/courses/1/study-plan"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.code").value(0));

        mockMvc.perform(post("/api/mobile/courses/1/study-plan/generations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"authorized\":true,\"goal\":\"目标\",\"dailyBudgetMinutes\":60}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.id").value("9"));
        verify(agent).generate(any(), any());

        mockMvc.perform(post("/api/mobile/courses/1/study-plan/adjustments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"authorized\":true,\"planVersion\":1,\"mistakes\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.noAdjustment").value(true));

        mockMvc.perform(post("/api/mobile/courses/1/study-plan/drafts/9/confirm")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"goal\":\"目标\",\"dailyBudgetMinutes\":60,\"items\":[]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACCEPTED"));
        mockMvc.perform(post("/api/mobile/courses/1/study-plan/drafts/9/reject"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REJECTED"));
        mockMvc.perform(post("/api/mobile/courses/1/study-plan/drafts/9/regenerate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value("10"));
        mockMvc.perform(put("/api/mobile/courses/1/study-plan/items/5/completion")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"completed\":true,\"version\":1}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completed").value(true));

        mockMvc.perform(put("/api/mobile/courses/1/study-plan/share")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"planId\":\"3\",\"enabled\":true}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.planId").value("3"))
                .andExpect(jsonPath("$.data.shared").value(true));
        verify(plans).updateShare(any(), any());
    }
}
