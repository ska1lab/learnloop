package cn.learnloop.web;

import cn.learnloop.common.exception.ServiceException;
import cn.learnloop.common.exception.enums.GlobalErrorCodeConstants;
import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.course.domain.analytics.AnalyticsMetaVO;
import cn.learnloop.system.course.domain.analytics.AnalyticsStudentPageQueryBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTrendVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsAttentionVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsExportBO;
import cn.learnloop.system.course.domain.analytics.AnalyticsTaskPageQueryBO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsKnowledgeListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsOverviewVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentDetailVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsStudentPageVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsSnapshotListVO;
import cn.learnloop.system.course.domain.analytics.CourseAnalyticsTaskPageVO;
import cn.learnloop.system.course.domain.analytics.MobileCourseAnalyticsVO;
import cn.learnloop.system.course.service.analytics.AnalyticsExportResult;
import cn.learnloop.system.course.service.analytics.AnalyticsExportService;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebCourseAnalyticsControllerTest {

    private ICourseAnalyticsService analyticsService;
    private AnalyticsExportService exportService;
    private IMobileCourseAnalyticsService mobileAnalyticsService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        analyticsService = mock(ICourseAnalyticsService.class);
        exportService = mock(AnalyticsExportService.class);
        mobileAnalyticsService = mock(IMobileCourseAnalyticsService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(
                        new WebCourseAnalyticsController(analyticsService, exportService),
                        new MobileCourseAnalyticsController(mobileAnalyticsService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresExplicitPreAuthorizeAnnotationsForAnalyticsEndpoints() throws Exception {
        assertPermission("getOverview", new Class<?>[]{Long.class, Long.class,
                HttpServletRequest.class, HttpServletResponse.class},
                "@ss.hasPermission('course:analytics:query')");
        assertPermission("pageTasks", new Class<?>[]{Long.class, Long.class, AnalyticsTaskPageQueryBO.class,
                HttpServletRequest.class, HttpServletResponse.class}, "@ss.hasPermission('course:analytics:query')");
        assertPermission("pageStudents", new Class<?>[]{Long.class, Long.class, AnalyticsStudentPageQueryBO.class,
                HttpServletRequest.class, HttpServletResponse.class}, "@ss.hasPermission('course:analytics:query')");
        assertPermission("getStudentDetail", new Class<?>[]{Long.class, Long.class, Long.class,
                HttpServletRequest.class, HttpServletResponse.class},
                "@ss.hasPermission('course:analytics:query')");
        assertPermission("listKnowledgePoints", new Class<?>[]{Long.class, Long.class,
                HttpServletRequest.class, HttpServletResponse.class}, "@ss.hasPermission('course:analytics:query')");
        assertPermission("listSnapshots", new Class<?>[]{Long.class,
                HttpServletRequest.class, HttpServletResponse.class}, "@ss.hasPermission('course:analytics:query')");
        assertPermission("getTrend", new Class<?>[]{Long.class, Long.class, String.class, String.class,
                String.class, HttpServletRequest.class, HttpServletResponse.class},
                "@ss.hasPermission('course:analytics:query')");
        assertPermission("getAttention", new Class<?>[]{Long.class, Long.class,
                HttpServletRequest.class, HttpServletResponse.class},
                "@ss.hasPermission('course:analytics:query')");
        assertPermission("export", new Class<?>[]{Long.class, CourseAnalyticsExportBO.class,
                HttpServletRequest.class, HttpServletResponse.class},
                "@ss.hasPermission('course:analytics:export') and @ss.hasPermission('course:analytics:query')");

        Method mobileMe = MobileCourseAnalyticsController.class.getMethod("getMyAnalytics",
                Long.class, HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:analytics:me')",
                mobileMe.getAnnotation(PreAuthorize.class).value());
        Method mobileTrend = MobileCourseAnalyticsController.class.getMethod("getMyTrend",
                Long.class, String.class, String.class, String.class,
                HttpServletRequest.class, HttpServletResponse.class);
        assertEquals("@ss.hasPermission('course:analytics:me')",
                mobileTrend.getAnnotation(PreAuthorize.class).value());
    }

    @Test
    void setsNoStoreHeadersAndDelegatesAllAnalyticsEndpoints() throws Exception {
        AnalyticsMetaVO meta = AnalyticsMetaVO.live("2026-12-28T00:00:00Z", "M2.4-v1");

        CourseAnalyticsOverviewVO overview = new CourseAnalyticsOverviewVO();
        overview.setMeta(meta);
        when(analyticsService.getOverview(any(), eq(10L), eq(99L), any(), any())).thenReturn(overview);
        mockMvc.perform(get("/api/web/courses/10/analytics").param("snapshotId", "99"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.code").value(0))
                .andExpect(jsonPath("$.data.meta.source").value("LIVE"));
        verify(analyticsService).getOverview(any(), eq(10L), eq(99L), any(),
                eq("/api/web/courses/10/analytics"));

        CourseAnalyticsTaskPageVO tasks = new CourseAnalyticsTaskPageVO();
        tasks.setMeta(meta);
        when(analyticsService.pageTasks(any(), eq(10L), eq(99L), any(), any(), any())).thenReturn(tasks);
        mockMvc.perform(get("/api/web/courses/10/analytics/tasks")
                        .param("snapshotId", "99")
                        .param("pageNo", "1")
                        .param("pageSize", "10")
                        .param("requirement", "REQUIRED")
                        .param("keyword", "索引"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.meta.metricVersion").value("M2.4-v1"));
        ArgumentCaptor<AnalyticsTaskPageQueryBO> taskQuery = ArgumentCaptor.forClass(AnalyticsTaskPageQueryBO.class);
        verify(analyticsService).pageTasks(any(), eq(10L), eq(99L), taskQuery.capture(), any(), any());
        assertEquals("REQUIRED", taskQuery.getValue().getRequirement());
        assertEquals("索引", taskQuery.getValue().getKeyword());

        CourseAnalyticsStudentPageVO students = new CourseAnalyticsStudentPageVO();
        students.setMeta(meta);
        when(analyticsService.pageStudents(any(), eq(10L), eq(99L), any(), any(), any())).thenReturn(students);
        mockMvc.perform(get("/api/web/courses/10/analytics/students")
                        .param("snapshotId", "99")
                        .param("scope", "HISTORICAL")
                        .param("keyword", "张"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));
        ArgumentCaptor<AnalyticsStudentPageQueryBO> studentQuery =
                ArgumentCaptor.forClass(AnalyticsStudentPageQueryBO.class);
        verify(analyticsService).pageStudents(any(), eq(10L), eq(99L), studentQuery.capture(), any(), any());
        assertEquals("HISTORICAL", studentQuery.getValue().getScope());
        assertEquals("张", studentQuery.getValue().getKeyword());

        CourseAnalyticsStudentDetailVO detail = new CourseAnalyticsStudentDetailVO();
        detail.setMeta(meta);
        when(analyticsService.getStudentDetail(any(), eq(10L), eq(88L), eq(99L), any(), any()))
                .thenReturn(detail);
        mockMvc.perform(get("/api/web/courses/10/analytics/students/88").param("snapshotId", "99"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));

        CourseAnalyticsKnowledgeListVO knowledge = new CourseAnalyticsKnowledgeListVO();
        knowledge.setMeta(meta);
        when(analyticsService.listKnowledgePoints(any(), eq(10L), eq(99L), any(), any())).thenReturn(knowledge);
        mockMvc.perform(get("/api/web/courses/10/analytics/knowledge-points").param("snapshotId", "99"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));

        CourseAnalyticsSnapshotListVO snapshots = new CourseAnalyticsSnapshotListVO();
        snapshots.setCourseId("10");
        when(analyticsService.listSnapshots(any(), eq(10L), any(), any())).thenReturn(snapshots);
        mockMvc.perform(get("/api/web/courses/10/analytics/snapshots"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.courseId").value("10"));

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

    @Test
    void trendAttentionAndMobileTrendDelegateWithQueryParametersAndNoStore() throws Exception {
        AnalyticsMetaVO meta = AnalyticsMetaVO.live("2026-12-28T00:00:00Z", "M2.4-v1");

        AnalyticsTrendVO trend = new AnalyticsTrendVO();
        trend.setMeta(meta);
        trend.setMode("RANGE");
        trend.setPresetDays(7);
        when(analyticsService.getTrend(any(), eq(10L), eq(99L), eq("7"), isNull(), isNull(), any(), any()))
                .thenReturn(trend);
        mockMvc.perform(get("/api/web/courses/10/analytics/trend")
                        .param("snapshotId", "99")
                        .param("range", "7"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(jsonPath("$.data.mode").value("RANGE"))
                .andExpect(jsonPath("$.data.presetDays").value(7));
        verify(analyticsService).getTrend(any(), eq(10L), eq(99L), eq("7"), isNull(), isNull(), any(),
                eq("/api/web/courses/10/analytics/trend"));

        CourseAnalyticsAttentionVO attention = new CourseAnalyticsAttentionVO();
        attention.setMeta(meta);
        attention.setRuleVersion(CourseAnalyticsAttentionVO.RULE_VERSION);
        when(analyticsService.getAttention(any(), eq(10L), eq(99L), any(), any())).thenReturn(attention);
        mockMvc.perform(get("/api/web/courses/10/analytics/attention").param("snapshotId", "99"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.ruleVersion").value("M2.4-attention-v1"));
        verify(analyticsService).getAttention(any(), eq(10L), eq(99L), any(),
                eq("/api/web/courses/10/analytics/attention"));

        AnalyticsTrendVO mobileTrend = new AnalyticsTrendVO();
        mobileTrend.setMeta(meta);
        mobileTrend.setMode("CUSTOM");
        mobileTrend.setFrom("2026-12-01");
        mobileTrend.setTo("2026-12-07");
        when(mobileAnalyticsService.getMyTrend(any(), eq(10L), isNull(), eq("2026-12-01"), eq("2026-12-07"),
                any(), any())).thenReturn(mobileTrend);
        mockMvc.perform(get("/api/mobile/courses/10/analytics/me/trend")
                        .param("from", "2026-12-01")
                        .param("to", "2026-12-07"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.mode").value("CUSTOM"))
                .andExpect(jsonPath("$.data.from").value("2026-12-01"));
        verify(mobileAnalyticsService).getMyTrend(any(), eq(10L), isNull(), eq("2026-12-01"), eq("2026-12-07"),
                any(), eq("/api/mobile/courses/10/analytics/me/trend"));
    }

    @Test
    void exportWritesXlsxBytesOnlyAfterServiceSuccess() throws Exception {
        byte[] bytes = new byte[]{'P', 'K', 3, 4, 9};
        AnalyticsExportResult file = new AnalyticsExportResult(
                bytes, "course-analytics-10-snapshot-99.xlsx", "ARCHIVE", "99", 2, 29, 2, 1, 3);
        when(exportService.export(any(), eq(10L), any(), any(), any())).thenReturn(file);

        mockMvc.perform(post("/api/web/courses/10/analytics/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"snapshotId\":\"99\",\"confirmed\":true}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.PRAGMA, "no-cache"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE,
                        "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"course-analytics-10-snapshot-99.xlsx\""))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, bytes.length))
                .andExpect(result -> assertEquals(new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1),
                        result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.ISO_8859_1)));

        ArgumentCaptor<CourseAnalyticsExportBO> body = ArgumentCaptor.forClass(CourseAnalyticsExportBO.class);
        verify(exportService).export(any(), eq(10L), body.capture(), any(),
                eq("/api/web/courses/10/analytics/export"));
        assertEquals(Boolean.TRUE, body.getValue().getConfirmed());
        assertEquals("99", body.getValue().getSnapshotId());
    }

    @Test
    void exportFailureReturnsJsonWithoutXlsxHeadersOrBytes() throws Exception {
        when(exportService.export(any(), eq(10L), any(), any(), any()))
                .thenThrow(new ServiceException(GlobalErrorCodeConstants.SERVICE_UNAVAILABLE,
                        "导出审计写入失败，未导出文件"));

        mockMvc.perform(post("/api/web/courses/10/analytics/export")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"confirmed\":true}"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(header().doesNotExist(HttpHeaders.CONTENT_DISPOSITION))
                .andExpect(header().doesNotExist(HttpHeaders.CONTENT_LENGTH))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(503))
                .andExpect(jsonPath("$.msg").value("导出审计写入失败，未导出文件"));
    }

    private static void assertPermission(String methodName, Class<?>[] parameterTypes, String expected) throws Exception {
        Method method = WebCourseAnalyticsController.class.getMethod(methodName, parameterTypes);
        assertEquals(expected, method.getAnnotation(PreAuthorize.class).value());
    }
}
