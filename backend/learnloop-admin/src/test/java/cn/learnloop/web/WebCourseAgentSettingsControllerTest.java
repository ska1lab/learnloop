package cn.learnloop.web;

import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.agent.domain.vo.CourseAgentSettingVO;
import cn.learnloop.system.agent.service.ICourseAgentSettingService;
import cn.learnloop.web.controller.web.WebCourseAgentSettingsController;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebCourseAgentSettingsControllerTest {

    private ICourseAgentSettingService service;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        service = mock(ICourseAgentSettingService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebCourseAgentSettingsController(service))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresSettingPermissionAndNoStoreForGetAndPut() throws Exception {
        var get = WebCourseAgentSettingsController.class.getMethod("get",
                Long.class, jakarta.servlet.http.HttpServletRequest.class,
                jakarta.servlet.http.HttpServletResponse.class);
        var update = WebCourseAgentSettingsController.class.getMethod("update",
                Long.class, cn.learnloop.system.agent.domain.bo.CourseAgentSettingBO.class,
                jakarta.servlet.http.HttpServletRequest.class,
                jakarta.servlet.http.HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:agent:setting:manage')",
                get.getAnnotation(PreAuthorize.class).value());
        assertEquals("@ss.hasPermission('course:agent:setting:manage')",
                update.getAnnotation(PreAuthorize.class).value());

        when(service.get(isNull(), eq(10L), any(), any()))
                .thenReturn(new CourseAgentSettingVO(true, true, true, 0, null));
        mockMvc.perform(get("/api/web/courses/10/agent/settings"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.enabled").value(true))
                .andExpect(jsonPath("$.data.canManage").value(true));

        when(service.update(isNull(), eq(10L), any(), any(), any()))
                .thenReturn(new CourseAgentSettingVO(false, true, true, 1, "2026-12-30T00:00:00Z"));
        mockMvc.perform(put("/api/web/courses/10/agent/settings")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false,\"version\":0}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andExpect(jsonPath("$.data.version").value(1));
    }
}
