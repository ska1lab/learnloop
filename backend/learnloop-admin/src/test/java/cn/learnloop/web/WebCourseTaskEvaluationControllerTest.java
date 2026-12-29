package cn.learnloop.web;

import cn.learnloop.framework.handler.GlobalExceptionHandler;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationCorrectBO;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationPublishBO;
import cn.learnloop.system.course.domain.task.CourseTaskEvaluationVO;
import cn.learnloop.system.course.domain.task.CourseTaskSubmissionQueryBO;
import cn.learnloop.system.course.service.task.ICourseTaskEvaluationService;
import cn.learnloop.web.controller.web.WebCourseTaskEvaluationController;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebCourseTaskEvaluationControllerTest {

    private ICourseTaskEvaluationService evaluationService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        evaluationService = mock(ICourseTaskEvaluationService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new WebCourseTaskEvaluationController(evaluationService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void declaresExplicitGradingPermissionOnEveryEndpoint() throws Exception {
        for (Method method : WebCourseTaskEvaluationController.class.getDeclaredMethods()) {
            if (method.isSynthetic()) {
                continue;
            }
            PreAuthorize annotation = method.getAnnotation(PreAuthorize.class);
            assertEquals("@ss.hasPermission('course:task:grade')", annotation.value(), method.getName());
        }
        assertEquals("@ss.hasPermission('course:task:grade')", WebCourseTaskEvaluationController.class
                .getDeclaredMethod("publishEvaluation", Long.class, Long.class, Long.class,
                        CourseTaskEvaluationPublishBO.class,
                        jakarta.servlet.http.HttpServletRequest.class,
                        jakarta.servlet.http.HttpServletResponse.class)
                .getAnnotation(PreAuthorize.class).value());
        assertEquals("@ss.hasPermission('course:task:grade')", WebCourseTaskEvaluationController.class
                .getDeclaredMethod("correctEvaluation", Long.class, Long.class, Long.class, Long.class,
                        CourseTaskEvaluationCorrectBO.class,
                        jakarta.servlet.http.HttpServletRequest.class,
                        jakarta.servlet.http.HttpServletResponse.class)
                .getAnnotation(PreAuthorize.class).value());
    }

    @Test
    void listsSubmissionsAndPublishesEvaluationWithNoStore() throws Exception {
        CourseTaskSubmissionQueryBO query = new CourseTaskSubmissionQueryBO();
        when(evaluationService.listSubmissions(isNull(), eq(10L), eq(20L), any(), any(), any()))
                .thenReturn(new cn.learnloop.system.course.domain.task.CourseTaskSubmissionPageVO());
        mockMvc.perform(get("/api/web/courses/10/tasks/20/submissions")
                        .param("status", "SUBMITTED"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.code").value(0));

        CourseTaskEvaluationVO vo = new CourseTaskEvaluationVO();
        vo.setId("701");
        vo.setScore(88);
        vo.setVersion(1);
        when(evaluationService.publishEvaluation(isNull(), eq(10L), eq(20L), eq(301L), any(), any(), any()))
                .thenReturn(vo);
        mockMvc.perform(post("/api/web/courses/10/tasks/20/submissions/301/evaluations")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"score\":88,\"feedback\":\"结构清晰\"}"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(jsonPath("$.data.id").value("701"))
                .andExpect(jsonPath("$.data.score").value(88));
    }
}
