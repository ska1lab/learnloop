package cn.learnloop.web;

import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.ai.monitoring.domain.vo.AiAdminRebuildResultVO;
import cn.learnloop.system.ai.monitoring.domain.vo.AiRuntimeOverviewVO;
import cn.learnloop.system.ai.monitoring.service.IAiMonitoringService;
import cn.learnloop.web.controller.web.WebSystemAiMonitoringController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebSystemAiMonitoringControllerTest {

    private IAiMonitoringService monitoringService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        monitoringService = mock(IAiMonitoringService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebSystemAiMonitoringController(monitoringService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresExplicitPreAuthorizeOnEveryEndpoint() {
        assertEquals("@ss.hasPermission('system:ai-monitoring:query')", preAuthorize("getOverview"));
        assertEquals("@ss.hasPermission('system:ai-monitoring:rebuild')", preAuthorize("rebuildCourse"));
    }

    @Test
    void overviewAndRebuildDelegateWithNoStore() throws Exception {
        AiRuntimeOverviewVO overview = new AiRuntimeOverviewVO();
        overview.setDate("2026-12-29");
        overview.setTodayTotalCalls(5);
        when(monitoringService.getRuntimeOverview(isNull(), any(), any())).thenReturn(overview);
        when(monitoringService.triggerCourseRebuild(isNull(), eq(42L), eq("admin-rebuild-1"), any(), any()))
                .thenReturn(new AiAdminRebuildResultVO("42", "REBUILD_REQUIRED", 2));

        mockMvc.perform(get("/api/web/system/ai-monitoring/overview"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.todayTotalCalls").value(5));

        mockMvc.perform(post("/api/web/system/ai-monitoring/courses/42/rebuild")
                        .header("Idempotency-Key", "admin-rebuild-1"))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store"))
                .andExpect(jsonPath("$.data.enqueuedCount").value(2));
    }

    private static String preAuthorize(String methodName) {
        for (Method method : WebSystemAiMonitoringController.class.getDeclaredMethods()) {
            if (method.getName().equals(methodName)) {
                PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
                assertNotNull(annotation, "missing @PreAuthorize on " + methodName);
                return annotation.value();
            }
        }
        throw new AssertionError("method not found: " + methodName);
    }
}
