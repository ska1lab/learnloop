package cn.learnloop.web;

import cn.learnloop.system.course.domain.analytics.AnalyticsMetaVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskPageQueryBO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsOverviewVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentDetailVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentPageVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsTaskPageVO;
import cn.learnloop.system.course.domain.analytics.MobileCourseAnalyticsVO;
import cn.learnloop.system.course.service.analytics.ICourseAnalyticsService;
import cn.learnloop.system.course.service.analytics.IMobileCourseAnalyticsService;
import cn.learnloop.web.controller.mobile.MobileCourseAnalyticsController;
import cn.learnloop.web.controller.web.WebCourseAnalyticsController;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.http.HttpHeaders;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebCourseAnalyticsControllerTest {

    private ICourseAnalyticsService analyticsService;
    private IMobileCourseAnalyticsService mobileAnalyticsService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        analyticsService = mock(ICourseAnalyticsService.class);
        mobileAnalyticsService = mock(IMobileCourseAnalyticsService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new WebCourseAnalyticsController(analyticsService),
                        new MobileCourseAnalyticsController(mobileAnalyticsService))
                .build();
    }

    @Test
    void declaresExplicitPreAuthorizeAnnotationsForAnalyticsEndpoints() throws Exception {
        assertPermission("getOverview", new Class<?>[]{Long.class, HttpServletRequest.class, HttpServletResponse.class},
                "@ss.hasPermission('course:analytics:query')");
        assertPermission("pageTasks", new Class<?>[]{Long.class, AnalyticsTaskPageQueryBO.class,
                HttpServletRequest.class, HttpServletResponse.class}, "@ss.hasPermission('course:analytics:query')");
        assertPermission("pageStudents", new Class<?>[]{Long.class, AnalyticsStudentPageQueryBO.class,
                HttpServletRequest.class, HttpServletResponse.class}, "@ss.hasPermission('course:analytics:query')");
        assertPermission("getStudentDetail", new Class<?>[]{Long.class, Long.class,
                HttpServletRequest.class, HttpServletResponse.class}, "@ss.hasPermission('course:analytics:query')");
        assertPermission("listKnowledgePoints", new Class<?>[]{Long.class,
                HttpServletRequest.class, HttpServletResponse.class}, "@ss.hasPermission('course:analytics:query')");

        Method mobileMe = MobileCourseAnalyticsController.class.getMethod("getMyAnalytics",
                Long.class, HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:analytics:me')",
                mobileMe.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    void setsNoStoreHeadersAndDelegatesAllAnalyticsEndpoints() throws Exception {
        AnalyticsMetaVO meta = AnalyticsMetaVO.live("2026-12-28T00:00:00Z", "M2.4-v1");

        CourseAnalyticsOverviewVO overview = new CourseAnalyticsOverviewVO();
        overview.setMeta(meta);
        when(analyticsService.getOverview(any(), eq(10L), any(), any())).thenReturn(overview);
        mockMvc.perform(get("/api/web/courses/10/analytics"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.meta.source").value("LIVE"));

        CourseAnalyticsTaskPageVO tasks = new CourseAnalyticsTaskPageVO();
        tasks.setMeta(meta);
        when(analyticsService.pageTasks(any(), eq(10L), any(), any(), any())).thenReturn(tasks);
        mockMvc.perform(get("/api/web/courses/10/analytics/tasks")
                        .param("pageNo", "1")
                        .param("pageSize", "10")
                        .param("requirement", "REQUIRED")
                        .param("keyword", "索引"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.meta.metricVersion").value("M2.4-v1"));
        ArgumentCaptor<AnalyticsTaskPageQueryBO> taskQuery = ArgumentCaptor.forClass(AnalyticsTaskPageQueryBO.class);
        verify(analyticsService).pageTasks(any(), eq(10L), taskQuery.capture(), any(), any());
        assertEquals("REQUIRED", taskQuery.getValue().getRequirement());
        assertEquals("索引", taskQuery.getValue().getKeyword());

        CourseAnalyticsStudentPageVO students = new CourseAnalyticsStudentPageVO();
        students.setMeta(meta);
        when(analyticsService.pageStudents(any(), eq(10L), any(), any(), any())).thenReturn(students);
        mockMvc.perform(get("/api/web/courses/10/analytics/students")
                        .param("scope", "HISTORICAL")
                        .param("keyword", "张"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));
        ArgumentCaptor<AnalyticsStudentPageQueryBO> studentQuery =
                ArgumentCaptor.forClass(AnalyticsStudentPageQueryBO.class);
        verify(analyticsService).pageStudents(any(), eq(10L), studentQuery.capture(), any(), any());
        assertEquals("HISTORICAL", studentQuery.getValue().getScope());
        assertEquals("张", studentQuery.getValue().getKeyword());

        CourseAnalyticsStudentDetailVO detail = new CourseAnalyticsStudentDetailVO();
        detail.setMeta(meta);
        when(analyticsService.getStudentDetail(any(), eq(10L), eq(88L), any(), any())).thenReturn(detail);
        mockMvc.perform(get("/api/web/courses/10/analytics/students/88"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));

        CourseAnalyticsKnowledgeListVO knowledge = new CourseAnalyticsKnowledgeListVO();
        knowledge.setMeta(meta);
        when(analyticsService.listKnowledgePoints(any(), eq(10L), any(), any())).thenReturn(knowledge);
        mockMvc.perform(get("/api/web/courses/10/analytics/knowledge-points"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));

        MobileCourseAnalyticsVO mine = new MobileCourseAnalyticsVO();
        mine.setMeta(meta);
        when(mobileAnalyticsService.getMyAnalytics(any(), eq(10L), any(), any())).thenReturn(mine);
        mockMvc.perform(get("/api/mobile/courses/10/analytics/me"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.meta.metricVersion").value("M2.4-v1"));
        verify(mobileAnalyticsService).getMyAnalytics(any(), eq(10L), any(),
                eq("/api/mobile/courses/10/analytics/me"));
    }

    private static void assertPermission(String methodName, Class<?>[] parameterTypes, String expected) throws Exception {
        Method method = WebCourseAnalyticsController.class.getMethod(methodName, parameterTypes);
        assertEquals(expected, method.getAnnotation(PreAuthorize.class).value());
    }
}
